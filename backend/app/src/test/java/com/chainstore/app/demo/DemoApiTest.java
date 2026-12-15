package com.chainstore.app.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 示例接口：统一响应、数据类型约定、分页、错误码、幂等（真实 Redis）、订单号。 */
class DemoApiTest extends IntegrationTest {

    private static final long M = 6001L;

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @Autowired
    StringRedisTemplate redis;

    @BeforeEach
    void cleanUp() {
        jdbc.sql("DELETE FROM sys_demo_note WHERE merchant_id = ?").param(M).update();
    }

    private MockHttpServletRequestBuilder createRequest(String key, String body) {
        return post("/api/merchant/v1/demo-notes")
                .header("Authorization", merchantToken(M))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private void seed(int count) throws Exception {
        for (int i = 1; i <= count; i++) {
            mvc.perform(createRequest(UUID.randomUUID().toString(),
                            "{\"title\":\"n" + i + "\",\"priceAmount\":" + (i * 100) + "}"))
                    .andExpect(jsonPath("$.code").value(0));
        }
    }

    @Test
    void createdRecordFollowsTheDataTypeConventions() throws Exception {
        MvcResult result = mvc.perform(createRequest(UUID.randomUUID().toString(),
                        "{\"title\":\"  蛋糕  \",\"priceAmount\":1999,\"status\":\"PUBLISHED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.msg").value("ok"))
                .andExpect(jsonPath("$.traceId").isString())
                .andReturn();
        JsonNode data = json.readTree(result.getResponse().getContentAsString()).get("data");

        assertThat(data.get("id").isString()).as("ID 是字符串").isTrue();
        assertThat(Long.parseLong(data.get("id").asString())).isGreaterThan(1L << 22);
        assertThat(data.get("priceAmount").isNumber()).as("金额是整数（分）").isTrue();
        assertThat(data.get("priceAmount").asLong()).isEqualTo(1999);
        assertThat(data.get("status").asString()).isEqualTo("PUBLISHED");
        assertThat(data.get("title").asString()).isEqualTo("蛋糕");
        assertThat(data.get("createdAt").asString()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\+08:00");

        // 数据库里：枚举是大写字符串，公共列已填充
        var row = jdbc.sql("SELECT status, created_by, updated_by, created_at, updated_at, deleted FROM sys_demo_note WHERE id = ?")
                .param(Long.parseLong(data.get("id").asString())).query().singleRow();
        assertThat(row.get("status")).isEqualTo("PUBLISHED");
        assertThat(row.get("created_by")).isEqualTo(M * 10);
        assertThat(row.get("updated_by")).isEqualTo(M * 10);
        assertThat(row.get("created_at")).isNotNull();
        assertThat(row.get("updated_at")).isNotNull();
    }

    @Test
    void pagingReturnsRequestedSliceWithTotalAndClampsPageSize() throws Exception {
        seed(5);

        mvc.perform(get("/api/merchant/v1/demo-notes?pageNo=2&pageSize=2&sort=priceAmount,asc").header("Authorization", merchantToken(M)))
                .andExpect(jsonPath("$.data.pageNo").value(2))
                .andExpect(jsonPath("$.data.pageSize").value(2))
                .andExpect(jsonPath("$.data.total").value(5))
                .andExpect(jsonPath("$.data.list.length()").value(2))
                .andExpect(jsonPath("$.data.list[0].title").value("n3"))
                .andExpect(jsonPath("$.data.list[1].title").value("n4"));
        // 超出最后一页：空列表而不是报错
        mvc.perform(get("/api/merchant/v1/demo-notes?pageNo=9&pageSize=2").header("Authorization", merchantToken(M)))
                .andExpect(jsonPath("$.data.list.length()").value(0))
                .andExpect(jsonPath("$.data.total").value(5));
        mvc.perform(get("/api/merchant/v1/demo-notes?pageSize=1000").header("Authorization", merchantToken(M)))
                .andExpect(jsonPath("$.data.pageSize").value(100));
        // 默认 pageNo=1、pageSize=20，默认按 id 倒序（最新的在前）
        mvc.perform(get("/api/merchant/v1/demo-notes").header("Authorization", merchantToken(M)))
                .andExpect(jsonPath("$.data.pageNo").value(1))
                .andExpect(jsonPath("$.data.pageSize").value(20))
                .andExpect(jsonPath("$.data.list[0].title").value("n5"));
    }

    @Test
    void sortSupportsMultipleFieldsAndRejectsFieldsOutsideWhitelist() throws Exception {
        seed(3);

        mvc.perform(get("/api/merchant/v1/demo-notes?sort=priceAmount,desc&sort=id,asc").header("Authorization", merchantToken(M)))
                .andExpect(jsonPath("$.data.list[0].title").value("n3"))
                .andExpect(jsonPath("$.data.list[2].title").value("n1"));
        mvc.perform(get("/api/merchant/v1/demo-notes?sort=title,asc").header("Authorization", merchantToken(M)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100005));
        mvc.perform(get("/api/merchant/v1/demo-notes").param("sort", "id;DROP TABLE sys_demo_note,asc").header("Authorization", merchantToken(M)))
                .andExpect(jsonPath("$.code").value(100005));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_demo_note WHERE merchant_id = ?").param(M).query(Long.class).single()).isEqualTo(3);
    }

    @Test
    void filterByEnumAndRejectUnknownEnumValue() throws Exception {
        mvc.perform(createRequest(UUID.randomUUID().toString(), "{\"title\":\"p\",\"priceAmount\":1,\"status\":\"PUBLISHED\"}"));
        mvc.perform(createRequest(UUID.randomUUID().toString(), "{\"title\":\"d\",\"priceAmount\":1}"));

        mvc.perform(get("/api/merchant/v1/demo-notes?status=PUBLISHED").header("Authorization", merchantToken(M)))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].title").value("p"));
        mvc.perform(get("/api/merchant/v1/demo-notes?status=NOPE").header("Authorization", merchantToken(M)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("status"));
    }

    @Test
    void cursorPagingWalksAllRowsExactlyOnce() throws Exception {
        seed(5);
        List<String> titles = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            MvcResult result = mvc.perform(get("/api/merchant/v1/demo-notes/feed?pageSize=2" + (cursor == null ? "" : "&cursor=" + cursor))
                            .header("Authorization", merchantToken(M)))
                    .andExpect(jsonPath("$.code").value(0)).andReturn();
            JsonNode data = json.readTree(result.getResponse().getContentAsString()).get("data");
            data.get("list").forEach(n -> titles.add(n.get("title").asString()));
            assertThat(data.get("hasMore").asBoolean()).isEqualTo(!data.get("nextCursor").isNull());
            cursor = data.get("nextCursor").isNull() ? null : data.get("nextCursor").asString();
            pages++;
        } while (cursor != null && pages < 10);

        assertThat(titles).containsExactly("n5", "n4", "n3", "n2", "n1");
        assertThat(pages).isEqualTo(3);

        mvc.perform(get("/api/merchant/v1/demo-notes/feed?cursor=@@@").header("Authorization", merchantToken(M)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100006));
    }

    @Test
    void validationErrorsListFields() throws Exception {
        mvc.perform(createRequest(UUID.randomUUID().toString(), "{\"title\":\" \",\"priceAmount\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.msg").value("参数校验失败"))
                .andExpect(jsonPath("$.data.errors[?(@.field=='title')].message").value("不能为空"))
                .andExpect(jsonPath("$.data.errors[?(@.field=='priceAmount')].message").value("必须大于 0"));
        mvc.perform(createRequest(UUID.randomUUID().toString(), "{\"title\":\"x\",\"priceAmount\":1,\"status\":\"published\"}"))
                .andExpect(jsonPath("$.code").value(100002));
    }

    @Test
    void notFoundIsBusinessErrorButUnknownPathIsHttp404() throws Exception {
        mvc.perform(get("/api/merchant/v1/demo-notes/123").header("Authorization", merchantToken(M)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(103901));
        mvc.perform(get("/api/merchant/v1/nothing-here").header("Authorization", merchantToken(M)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(103001));
    }

    @Test
    void idempotencyKeyReplaysTheStoredResultFromRedisFor24Hours() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = "{\"title\":\"once\",\"priceAmount\":100}";

        String first = mvc.perform(createRequest(key, body)).andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString();
        String second = mvc.perform(createRequest(key, body))
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andReturn().getResponse().getContentAsString();

        assertThat(second).isEqualTo(first);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_demo_note WHERE merchant_id = ?").param(M).query(Long.class).single())
                .as("同一个 key 只创建一条").isEqualTo(1);

        Set<String> keys = redis.keys("idem:*");
        assertThat(keys).isNotEmpty();
        long maxTtl = keys.stream().mapToLong(k -> redis.getExpire(k)).max().orElse(0);
        assertThat(maxTtl).isBetween(24 * 3600L - 120, 24 * 3600L);
        // key 是摘要，不含原始 Idempotency-Key
        assertThat(keys).noneMatch(k -> k.contains(key));

        mvc.perform(post("/api/merchant/v1/demo-notes").header("Authorization", merchantToken(M))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(100003));
    }

    @Test
    void concurrentRequestsWithTheSameKeyCreateExactlyOneRecord() throws Exception {
        String key = UUID.randomUUID().toString();
        Callable<String> call = () -> mvc.perform(createRequest(key, "{\"title\":\"race\",\"priceAmount\":100}"))
                .andReturn().getResponse().getContentAsString();
        List<String> bodies = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(executor.submit(call));
            }
            for (Future<String> future : futures) {
                bodies.add(future.get());
            }
        }

        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_demo_note WHERE merchant_id = ?").param(M).query(Long.class).single())
                .isEqualTo(1);
        // 每个响应要么是成功结果（首次或重放），要么是"处理中"
        Set<Integer> codes = new HashSet<>();
        for (String body : bodies) {
            codes.add(json.readTree(body).get("code").asInt());
        }
        assertThat(codes).isSubsetOf(0, 103002).contains(0);
    }

    @Test
    void orderNoIs18DigitsAndUniqueAcrossConcurrentCalls() throws Exception {
        Set<String> seen = java.util.concurrent.ConcurrentHashMap.newKeySet();
        try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 200; i++) {
                futures.add(executor.submit(() -> {
                    MvcResult result = mvc.perform(post("/api/merchant/v1/demo-notes/order-no")
                            .header("Authorization", merchantToken(M))).andReturn();
                    seen.add(json.readTree(result.getResponse().getContentAsString()).get("data").asString());
                    return null;
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        }

        assertThat(seen).hasSize(200).allMatch(no -> no.matches("20\\d{16}"));
    }

    @Test
    void platformAndMallDemoEndpoints() throws Exception {
        mvc.perform(get("/api/platform/v1/demo/ping").header("Authorization", platformToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.realm").value("PLATFORM"))
                .andExpect(jsonPath("$.data.userId").value("1"))
                .andExpect(jsonPath("$.data.shopCode").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.serverTime").value(org.hamcrest.Matchers.endsWith("+08:00")));
        mvc.perform(get("/api/platform/v1/demo/ping").header("Authorization", merchantToken(M)))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/mall/v1/" + shopCode(M) + "/demo/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.shopCode").value(shopCode(M)))
                .andExpect(jsonPath("$.data.userId").value(org.hamcrest.Matchers.nullValue()));
    }
}
