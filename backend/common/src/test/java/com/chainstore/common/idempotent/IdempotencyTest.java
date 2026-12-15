package com.chainstore.common.idempotent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.TokenService;
import com.chainstore.common.testapp.InMemoryIdempotencyStore;
import com.chainstore.common.testapp.TestApplication;
import com.chainstore.common.testapp.TestController;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(classes = TestApplication.class)
@AutoConfigureMockMvc
class IdempotencyTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    TokenService tokens;
    @Autowired
    TestController controller;
    @Autowired
    InMemoryIdempotencyStore store;

    @BeforeEach
    void reset() {
        controller.reset(false);
        store.clear();
    }

    private MockHttpServletRequestBuilder order(long userId, String key) {
        MockHttpServletRequestBuilder request = post("/api/merchant/v1/orders")
                .header("Authorization", "Bearer " + tokens.issue(new LoginUser(
                        com.chainstore.common.security.Realm.MERCHANT, userId, 7L, null)));
        return key == null ? request : request.header("Idempotency-Key", key);
    }

    @Test
    void sameKeyExecutesOnceAndReplaysTheSameResponse() throws Exception {
        MvcResult first = mvc.perform(order(1, "key-0000-0001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(1))
                .andExpect(header().doesNotExist("Idempotency-Replayed"))
                .andReturn();
        MvcResult second = mvc.perform(order(1, "key-0000-0001"))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andReturn();

        assertThat(controller.executions()).isEqualTo(1);
        assertThat(second.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        assertThat(second.getResponse().getContentType()).startsWith("application/json");
    }

    @Test
    void differentKeysExecuteSeparately() throws Exception {
        mvc.perform(order(1, "key-0000-000a")).andExpect(jsonPath("$.data").value(1));
        mvc.perform(order(1, "key-0000-000b")).andExpect(jsonPath("$.data").value(2));
    }

    @Test
    void missingOrMalformedKeyIsRejectedBeforeBusinessRuns() throws Exception {
        mvc.perform(order(1, null)).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(100003));
        mvc.perform(order(1, "short")).andExpect(jsonPath("$.code").value(100004));
        mvc.perform(order(1, "has spaces in the key")).andExpect(jsonPath("$.code").value(100004));
        mvc.perform(order(1, "k".repeat(200))).andExpect(jsonPath("$.code").value(100004));

        assertThat(controller.executions()).isZero();
        assertThat(store.size()).isZero();
    }

    @Test
    void businessFailureIsAlsoReplayedNotReExecuted() throws Exception {
        mvc.perform(order(1, "key-0000-0002").param("mode", "biz")).andExpect(jsonPath("$.code").value(152001));
        mvc.perform(order(1, "key-0000-0002").param("mode", "biz"))
                .andExpect(jsonPath("$.code").value(152001))
                .andExpect(jsonPath("$.msg").value("库存不足：可乐"))
                .andExpect(header().string("Idempotency-Replayed", "true"));

        assertThat(controller.executions()).isEqualTo(1);
    }

    @Test
    void serverErrorIsNotCachedSoTheClientCanRetryWithTheSameKey() throws Exception {
        mvc.perform(order(1, "key-0000-0003").param("mode", "crash")).andExpect(status().isInternalServerError());
        mvc.perform(order(1, "key-0000-0003"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(header().doesNotExist("Idempotency-Replayed"));

        assertThat(controller.executions()).isEqualTo(2);
    }

    @Test
    void sameKeyFromAnotherUserOrAnotherEndpointIsIndependent() throws Exception {
        mvc.perform(order(1, "key-0000-0004")).andExpect(jsonPath("$.data").value(1));
        // 别的用户用同一个 key：不会读到用户 1 的结果
        mvc.perform(order(2, "key-0000-0004"))
                .andExpect(jsonPath("$.data").value(2))
                .andExpect(header().doesNotExist("Idempotency-Replayed"));
        // 同一用户在另一个接口用同一个 key
        mvc.perform(post("/api/merchant/v1/refunds")
                        .header("Authorization", "Bearer " + tokens.issue(LoginUser.merchant(1L, 7L)))
                        .header("Idempotency-Key", "key-0000-0004"))
                .andExpect(jsonPath("$.data").value(3));
    }

    @Test
    void unauthenticatedRequestNeverReachesTheIdempotencyStore() throws Exception {
        mvc.perform(post("/api/merchant/v1/orders").header("Idempotency-Key", "key-0000-0005"))
                .andExpect(status().isUnauthorized());

        assertThat(store.size()).isZero();
    }

    @Test
    void concurrentDuplicateGetsInProgressAndBusinessRunsOnce() throws Exception {
        controller.reset(true);
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<MvcResult> first = executor.submit(() -> mvc.perform(order(1, "key-0000-0006")).andReturn());
            assertThat(controller.awaitEntered()).isTrue();

            mvc.perform(order(1, "key-0000-0006"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(103002));

            controller.unblock();
            assertThat(first.get(5, TimeUnit.SECONDS).getResponse().getContentAsString()).contains("\"code\":0");
        }
        assertThat(controller.executions()).isEqualTo(1);
        // 第一个请求完成后，重复请求得到它的结果
        mvc.perform(order(1, "key-0000-0006"))
                .andExpect(jsonPath("$.data").value(1))
                .andExpect(header().string("Idempotency-Replayed", "true"));
    }
}
