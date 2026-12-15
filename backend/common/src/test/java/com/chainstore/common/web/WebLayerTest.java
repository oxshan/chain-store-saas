package com.chainstore.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.TokenService;
import com.chainstore.common.testapp.TestApplication;
import com.chainstore.common.security.SecurityProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 统一响应体、HTTP 状态码规则、参数校验、认证与商户上下文，走完整的过滤器链。 */
@SpringBootTest(classes = TestApplication.class)
@AutoConfigureMockMvc
class WebLayerTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    TokenService tokens;
    @Autowired
    SecurityProperties securityProperties;

    private String merchant(long merchantId, String... roles) {
        return "Bearer " + tokens.issue(LoginUser.merchant(1001L, merchantId, roles));
    }

    // ---------- 统一响应体与分页 ----------

    @Test
    void successEnvelopeAndPageShape() throws Exception {
        mvc.perform(get("/api/merchant/v1/things?pageNo=2&pageSize=500").header("Authorization", merchant(7)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.msg").value("ok"))
                .andExpect(jsonPath("$.traceId").isString())
                .andExpect(jsonPath("$.data.list.length()").value(2))
                .andExpect(jsonPath("$.data.pageNo").value(2))
                .andExpect(jsonPath("$.data.pageSize").value(100))
                .andExpect(jsonPath("$.data.total").value(135));
    }

    @Test
    void traceIdIsEchoedInHeaderAndBodyAndUpstreamIdIsReused() throws Exception {
        MvcResult generated = mvc.perform(get("/api/merchant/v1/things").header("Authorization", merchant(7))).andReturn();
        String traceId = generated.getResponse().getHeader("X-Trace-Id");
        assertThat(traceId).matches("[0-9a-f]{32}");
        assertThat(generated.getResponse().getContentAsString()).contains("\"traceId\":\"" + traceId + "\"");

        mvc.perform(get("/api/merchant/v1/things").header("Authorization", merchant(7)).header("X-Trace-Id", "upstream-trace-0001"))
                .andExpect(header().string("X-Trace-Id", "upstream-trace-0001"))
                .andExpect(jsonPath("$.traceId").value("upstream-trace-0001"));

        // 不合法的上游 traceId（可能用于日志注入）不沿用
        mvc.perform(get("/api/merchant/v1/things").header("Authorization", merchant(7)).header("X-Trace-Id", "bad id\twith spaces"))
                .andExpect(jsonPath("$.traceId").value(org.hamcrest.Matchers.matchesPattern("[0-9a-f]{32}")));
    }

    @Test
    void longIdsAreStringsAndNullsAreKeptOverHttp() throws Exception {
        mvc.perform(get("/api/merchant/v1/whoami").header("Authorization", merchant(9007199254740993L)))
                .andExpect(jsonPath("$.data.userId").value("1001"))
                .andExpect(jsonPath("$.data.merchantId").value("9007199254740993"))
                .andExpect(jsonPath("$.data.claimedMerchantId").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data", org.hamcrest.Matchers.hasKey("claimedMerchantId")));
    }

    // ---------- 错误：业务失败 200，协议级错误用对应状态码 ----------

    @Test
    void bizErrorIsHttp200WithCodeAndFormattedMessage() throws Exception {
        mvc.perform(get("/api/merchant/v1/biz-error").header("Authorization", merchant(7)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(152001))
                .andExpect(jsonPath("$.msg").value("库存不足：可乐"))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.traceId").isString());
    }

    @Test
    void uncaughtExceptionIs500WithoutLeakingInternals() throws Exception {
        MvcResult result = mvc.perform(get("/api/merchant/v1/crash").header("Authorization", merchant(7)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(109001))
                .andExpect(jsonPath("$.traceId").isString())
                .andReturn();

        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("SELECT").doesNotContain("IllegalStateException").doesNotContain("内部细节");
    }

    @Test
    void unknownPathUnderAuthenticatedPrefixIs404Envelope() throws Exception {
        mvc.perform(get("/api/merchant/v1/no-such-thing").header("Authorization", merchant(7)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(103001))
                .andExpect(jsonPath("$.traceId").isString());
    }

    @Test
    void wrongMethodIs405Envelope() throws Exception {
        mvc.perform(delete("/api/merchant/v1/things").header("Authorization", merchant(7)))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value(100007));
    }

    // ---------- 参数校验 ----------

    @Test
    void bodyValidationFailureListsEveryFieldWithNestedPath() throws Exception {
        mvc.perform(post("/api/merchant/v1/things").header("Authorization", merchant(7))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"\",\"skus\":[{\"price\":0}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.msg").value("参数校验失败"))
                .andExpect(jsonPath("$.data.errors.length()").value(2))
                .andExpect(jsonPath("$.data.errors[?(@.field=='skus[0].price')].message").value("必须大于 0"))
                .andExpect(jsonPath("$.data.errors[?(@.field=='title')].message").value("不能为空"));
    }

    @Test
    void methodParameterConstraintIsReportedByParameterName() throws Exception {
        mvc.perform(get("/api/merchant/v1/things/5?qty=0").header("Authorization", merchant(7)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("qty"));
    }

    @Test
    void malformedJsonWrongTypeAndBadTimeAre200WithMalformedCode() throws Exception {
        mvc.perform(post("/api/merchant/v1/things").header("Authorization", merchant(7))
                        .contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100002));
        mvc.perform(get("/api/merchant/v1/things/abc").header("Authorization", merchant(7)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100002))
                .andExpect(jsonPath("$.msg").value("请求格式错误"));
        mvc.perform(post("/api/merchant/v1/things").header("Authorization", merchant(7))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"t\",\"skus\":[{\"price\":1}],\"at\":\"yesterday\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100002));
    }

    @Test
    void validBodyRoundTripsTimeWithOffset() throws Exception {
        mvc.perform(post("/api/merchant/v1/things").header("Authorization", merchant(7))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"t\",\"skus\":[{\"price\":1}],\"at\":\"2026-12-15T08:30:00Z\"}"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.at").value("2026-12-15T16:30:00+08:00"))
                .andExpect(jsonPath("$.data.skus[0].price").value(1));
    }

    @Test
    void oversizedBodyIsRejectedWith413() throws Exception {
        String big = "{\"title\":\"" + "x".repeat(4096) + "\",\"skus\":[{\"price\":1}]}";

        mvc.perform(post("/api/merchant/v1/things").header("Authorization", merchant(7))
                        .contentType(MediaType.APPLICATION_JSON).content(big))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.code").value(100009));
    }

    // ---------- 认证：401 / 403 ----------

    @Test
    void missingInvalidOrExpiredTokenIs401Envelope() throws Exception {
        mvc.perform(get("/api/merchant/v1/things"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(101001))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.traceId").isString());
        mvc.perform(get("/api/merchant/v1/things").header("Authorization", "Bearer not.a.jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(101001));
        String expired = new TokenService(securityProperties, Clock.fixed(Instant.parse("2020-01-01T00:00:00Z"), ZoneOffset.UTC))
                .issue(LoginUser.merchant(1L, 7L));
        mvc.perform(get("/api/merchant/v1/things").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(101001));
    }

    @Test
    void tokensDoNotCrossRealms() throws Exception {
        String platform = "Bearer " + tokens.issue(LoginUser.platform(1L));
        String customer = "Bearer " + tokens.issue(LoginUser.customer(5L));

        mvc.perform(get("/api/platform/v1/things").header("Authorization", merchant(7))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/merchant/v1/things").header("Authorization", platform)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/merchant/v1/things").header("Authorization", customer)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/platform/v1/things").header("Authorization", platform))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void lackingRoleIs403Envelope() throws Exception {
        mvc.perform(get("/api/merchant/v1/owner-only").header("Authorization", merchant(7, "CLERK")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(101002))
                .andExpect(jsonPath("$.traceId").isString());
        mvc.perform(get("/api/merchant/v1/owner-only").header("Authorization", merchant(7, "OWNER")))
                .andExpect(status().isOk());
    }

    @Test
    void pathsOutsideTheKnownPrefixesAreDeniedByDefault() throws Exception {
        mvc.perform(get("/internal/anything")).andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/anything").header("Authorization", "Bearer " + tokens.issue(LoginUser.customer(5L))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(101002));
    }

    @Test
    void mallIsOpenToGuestsButLoginRequiredEndpointsStillNeedCustomerToken() throws Exception {
        String customer = "Bearer " + tokens.issue(LoginUser.customer(5L));

        mvc.perform(get("/api/mall/v1/shop1/public")).andExpect(jsonPath("$.data").value("shop1:guest"));
        mvc.perform(get("/api/mall/v1/shop1/public").header("Authorization", customer))
                .andExpect(jsonPath("$.data").value("shop1:5"));
        mvc.perform(get("/api/mall/v1/shop1/mine")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/mall/v1/shop1/mine").header("Authorization", customer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value("5"));
        // 商户 token 不能当顾客 token 用
        mvc.perform(get("/api/mall/v1/shop1/public").header("Authorization", merchant(7))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/callback/v1/echo")).andExpect(status().isOk());
    }

    // ---------- 商户上下文只来自 token ----------

    @Test
    void merchantIdComesFromTokenAndClientSuppliedValuesAreIgnored() throws Exception {
        mvc.perform(get("/api/merchant/v1/whoami?merchantId=999")
                        .header("Authorization", merchant(7))
                        .header("X-Merchant-Id", "999"))
                .andExpect(jsonPath("$.data.merchantId").value("7"));
    }

    @Test
    void merchantContextDoesNotLeakBetweenRequests() throws Exception {
        mvc.perform(get("/api/merchant/v1/whoami").header("Authorization", merchant(7)))
                .andExpect(jsonPath("$.data.merchantId").value("7"));
        mvc.perform(get("/api/merchant/v1/whoami").header("Authorization", merchant(8)))
                .andExpect(jsonPath("$.data.merchantId").value("8"));
        // 同一线程上紧接着的平台请求看不到上一个请求的商户
        mvc.perform(get("/api/platform/v1/things").header("Authorization", "Bearer " + tokens.issue(LoginUser.platform(1L))))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
        assertThat(com.chainstore.common.tenant.MerchantContext.get()).isNull();
    }
}
