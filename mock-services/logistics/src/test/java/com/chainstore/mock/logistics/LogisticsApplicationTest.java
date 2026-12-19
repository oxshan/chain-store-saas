package com.chainstore.mock.logistics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.mock.logistics.enums.TrackState;
import com.chainstore.mock.logistics.job.LogisticsScheduler;
import com.chainstore.mock.logistics.service.impl.Kuaidi100Sign;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 真实 MySQL（Testcontainers）上的完整流程：实时查询、订阅、自动 / 手动推进、推送与重试、网页。
 * 定时任务不启动，测试里拨动时钟后手动跑一轮 {@link LogisticsScheduler#tick()}。
 */
@SpringBootTest(properties = {
    "mock-logistics.customer=" + LogisticsApplicationTest.CUSTOMER,
    "mock-logistics.key=" + LogisticsApplicationTest.KEY,
    "mock-logistics.scheduler-enabled=false",
    "mock-logistics.push-timeout=3s"
})
@AutoConfigureMockMvc
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class LogisticsApplicationTest {

    static final String CUSTOMER = "TESTCUSTOMER0123456789ABCDEF0123";
    static final String KEY = "testKey123456789";
    private static final String SALT = "test-salt-0123456789";
    private static final Duration STEP = Duration.ofMinutes(1);
    private static final Duration RETRY = Duration.ofMinutes(30);

    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withDatabaseName("mock_logistics")
            .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci");

    static final CallbackReceiver RECEIVER = new CallbackReceiver();

    static {
        MYSQL.start();
    }

    @TestConfiguration
    static class ClockConfig {
        @Bean
        @Primary
        Clock testClock() {
            return new MutableClock();
        }
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @Autowired
    Clock clock;
    @Autowired
    LogisticsScheduler scheduler;

    @AfterAll
    static void stopReceiver() {
        RECEIVER.close();
    }

    @BeforeEach
    void cleanUp() {
        for (String table : List.of("push_log", "push_task", "waybill_trace", "waybill")) {
            jdbc.sql("DELETE FROM " + table).update();
        }
        ((MutableClock) clock).reset();
        RECEIVER.reset();
    }

    // ---------- 辅助 ----------

    private void elapse(Duration duration) {
        ((MutableClock) clock).advance(duration);
        scheduler.tick();
    }

    private ResultActions query(String param, String sign) throws Exception {
        return mvc.perform(post("/poll/query.do").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("customer", CUSTOMER).param("sign", sign).param("param", param));
    }

    private ResultActions query(String param) throws Exception {
        return query(param, Kuaidi100Sign.query(param, KEY, CUSTOMER));
    }

    private static String queryParam(String com, String num, String resultv2) {
        return "{\"com\":\"" + com + "\",\"num\":\"" + num + "\",\"phone\":\"\",\"resultv2\":\"" + resultv2 + "\"}";
    }

    private static String subscribeParam(String company, String number, String key, String callbackUrl, String salt, String resultv2) {
        return "{\"company\":\"" + company + "\",\"number\":\"" + number + "\",\"key\":\"" + key + "\",\"parameters\":{"
                + "\"callbackurl\":\"" + callbackUrl + "\"" + (salt == null ? "" : ",\"salt\":\"" + salt + "\"")
                + ",\"resultv2\":\"" + resultv2 + "\"}}";
    }

    private ResultActions subscribe(String param) throws Exception {
        return mvc.perform(post("/poll").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("schema", "json").param("param", param));
    }

    private void subscribeOk(String company, String number) throws Exception {
        subscribe(subscribeParam(company, number, KEY, RECEIVER.url(), SALT, "4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(true))
                .andExpect(jsonPath("$.returnCode").value("200"))
                .andExpect(jsonPath("$.message").value("提交成功"));
    }

    private long waybillId(String com, String num) {
        return jdbc.sql("SELECT id FROM waybill WHERE com = ? AND num = ?").params(com, num).query(Long.class).single();
    }

    private JsonNode lastPushParam() {
        return json.readTree(RECEIVER.last().param());
    }

    private String taskStatus(long waybillId) {
        return jdbc.sql("SELECT status FROM push_task WHERE waybill_id = ? ORDER BY id DESC LIMIT 1").param(waybillId)
                .query(String.class).single();
    }

    // ---------- 测试 ----------

    @Test
    void healthCheckIsUp() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void queryCreatesAnUnsubscribedWaybillWithOneCollectedTrace() throws Exception {
        query(queryParam("yuantong", "YT0000000001", ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.status").value("200"))
                .andExpect(jsonPath("$.state").value("1"))
                .andExpect(jsonPath("$.ischeck").value("0"))
                .andExpect(jsonPath("$.com").value("yuantong"))
                .andExpect(jsonPath("$.nu").value("YT0000000001"))
                .andExpect(jsonPath("$.condition").value("00"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].context").value(TrackState.COLLECTED.defaultContext()))
                .andExpect(jsonPath("$.data[0].time").value(org.hamcrest.Matchers.matchesPattern("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}")))
                // 没开 resultv2：没有状态名称和行政区域
                .andExpect(jsonPath("$.data[0].status").doesNotExist())
                .andExpect(jsonPath("$.data[0].areaName").doesNotExist())
                .andExpect(jsonPath("$.routeInfo").doesNotExist());

        // 再查一次不会重复创建
        query(queryParam("yuantong", "YT0000000001", "")).andExpect(jsonPath("$.data.length()").value(1));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM waybill").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT subscribed FROM waybill").query(Boolean.class).single()).isFalse();

        // 未订阅的运单照样自动推进，但不推送
        elapse(STEP);
        query(queryParam("yuantong", "YT0000000001", "")).andExpect(jsonPath("$.data.length()").value(2));
        assertThat(RECEIVER.received()).isEmpty();
    }

    @Test
    void queryFieldsDependOnResultv2AndOrder() throws Exception {
        query(queryParam("zhongtong", "ZT0000000001", "1"));
        long id = waybillId("zhongtong", "ZT0000000001");
        elapse(STEP);
        elapse(STEP);

        // resultv2=1：物流状态名称 + 行政区域，没有高级状态值；顶层 state 是物流状态值
        query(queryParam("zhongtong", "ZT0000000001", "1"))
                .andExpect(jsonPath("$.state").value("0"))
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].status").value("在途"))
                .andExpect(jsonPath("$.data[0].areaName").value("上海,上海市,青浦区"))
                .andExpect(jsonPath("$.data[0].areaCode").value("CN310118000000"))
                .andExpect(jsonPath("$.data[0].statusCode").doesNotExist())
                .andExpect(jsonPath("$.data[2].status").value("揽收"));

        // resultv2=4：高级物流状态名称和状态值、位置、路由信息；顶层 state 是高级物流状态值
        query(queryParam("zhongtong", "ZT0000000001", "4"))
                .andExpect(jsonPath("$.state").value("1001"))
                .andExpect(jsonPath("$.data[0].status").value("到达派件城市"))
                .andExpect(jsonPath("$.data[0].statusCode").value("1001"))
                .andExpect(jsonPath("$.data[0].location").value("上海市,青浦区"))
                .andExpect(jsonPath("$.data[0].areaCenter").value("121.124178,31.150681"))
                .andExpect(jsonPath("$.data[0].areaPinYin").value("qing pu qu"))
                .andExpect(jsonPath("$.data[1].statusCode").value("0"))
                .andExpect(jsonPath("$.data[2].statusCode").value("1"))
                .andExpect(jsonPath("$.routeInfo.from.name").value("广东,深圳市,南山区"))
                .andExpect(jsonPath("$.routeInfo.cur.number").value("CN310118000000"))
                .andExpect(jsonPath("$.routeInfo.to.name").value("上海,上海市,浦东新区"))
                .andExpect(jsonPath("$.isLoop").value(false));

        // order=asc：最早的在最前
        String asc = "{\"com\":\"zhongtong\",\"num\":\"ZT0000000001\",\"resultv2\":\"4\",\"order\":\"asc\"}";
        query(asc).andExpect(jsonPath("$.data[0].statusCode").value("1")).andExpect(jsonPath("$.data[2].statusCode").value("1001"));

        // 轨迹时间严格递增
        List<String> times = jdbc.sql("SELECT DATE_FORMAT(trace_time, '%Y-%m-%d %H:%i:%s') FROM waybill_trace WHERE waybill_id = ? ORDER BY id")
                .param(id).query(String.class).list();
        assertThat(times).hasSize(3).isSorted().doesNotHaveDuplicates();
    }

    @Test
    void queryRejectsBadCredentialsSignaturesAndParams() throws Exception {
        String param = queryParam("yuantong", "YT0000000002", "");
        String sign = Kuaidi100Sign.query(param, KEY, CUSTOMER);

        // 签名不对：密钥不对、param 被改、拼接顺序不对
        query(param, Kuaidi100Sign.query(param, "another-key", CUSTOMER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.returnCode").value("503"))
                .andExpect(jsonPath("$.message").value("验证签名失败"));
        query(param.replace("YT0000000002", "YT0000000009"), sign).andExpect(jsonPath("$.returnCode").value("503"));
        query(param, Kuaidi100Sign.md5Upper(KEY + param + CUSTOMER)).andExpect(jsonPath("$.returnCode").value("503"));
        // 小写的签名也接受（快递 100 文档要求大写，这里不为难调用方）
        query(param, sign.toLowerCase()).andExpect(jsonPath("$.message").value("ok"));

        // customer 不对
        mvc.perform(post("/poll/query.do").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("customer", "SOMEONE-ELSE").param("sign", Kuaidi100Sign.query(param, KEY, "SOMEONE-ELSE")).param("param", param))
                .andExpect(jsonPath("$.returnCode").value("400")).andExpect(jsonPath("$.message").value("找不到对应公司"));
        // 缺参数
        mvc.perform(post("/poll/query.do").contentType(MediaType.APPLICATION_FORM_URLENCODED).param("customer", CUSTOMER).param("param", param))
                .andExpect(jsonPath("$.returnCode").value("400")).andExpect(jsonPath("$.message").value("数据不完整"));
        query("{\"com\":\"yuantong\"}").andExpect(jsonPath("$.returnCode").value("400"));
        // param 不是 JSON 对象
        query("not json").andExpect(jsonPath("$.returnCode").value("501")).andExpect(jsonPath("$.message").value("请求数据格式错误"));
        query("[]").andExpect(jsonPath("$.returnCode").value("501"));
        // 公司编码必须是小写字母数字
        query(queryParam("YuanTong", "YT0000000002", "")).andExpect(jsonPath("$.returnCode").value("401"))
                .andExpect(jsonPath("$.message").value("不支持此快递公司"));
        // 单号长度 6–40
        query(queryParam("yuantong", "12345", "")).andExpect(jsonPath("$.returnCode").value("500"));
        query(queryParam("yuantong", "1".repeat(41), "")).andExpect(jsonPath("$.returnCode").value("500"));
        // 只支持默认的 MD5 签名
        mvc.perform(post("/poll/query.do").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("customer", CUSTOMER).param("sign", sign).param("signType", "SHA256").param("param", param))
                .andExpect(jsonPath("$.returnCode").value("503"));

        // 只有那一次小写签名的查询建了运单
        assertThat(jdbc.sql("SELECT num FROM waybill").query(String.class).list()).containsExactly("YT0000000002");
    }

    @Test
    void subscribeRejectsBadKeyCompanyNumberCallbackAndDuplicates() throws Exception {
        subscribe(subscribeParam("yuantong", "YT0000000003", "wrong-key", RECEIVER.url(), SALT, "4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.returnCode").value("600"));
        subscribe(subscribeParam("YUANTONG", "YT0000000003", KEY, RECEIVER.url(), SALT, "4")).andExpect(jsonPath("$.returnCode").value("700"));
        subscribe(subscribeParam("", "YT0000000003", KEY, RECEIVER.url(), SALT, "4")).andExpect(jsonPath("$.returnCode").value("700"));
        subscribe(subscribeParam("yuantong", "123", KEY, RECEIVER.url(), SALT, "4")).andExpect(jsonPath("$.returnCode").value("701"));
        subscribe(subscribeParam("yuantong", "YT0000000003", KEY, "ftp://example.com/x", SALT, "4")).andExpect(jsonPath("$.returnCode").value("701"));
        subscribe(subscribeParam("yuantong", "YT0000000003", KEY, "not a url", SALT, "4")).andExpect(jsonPath("$.returnCode").value("701"));
        subscribe("{\"company\":\"yuantong\",\"number\":\"YT0000000003\",\"key\":\"" + KEY + "\"}").andExpect(jsonPath("$.returnCode").value("701"));
        subscribe("not json").andExpect(jsonPath("$.returnCode").value("701"));
        mvc.perform(post("/poll").contentType(MediaType.APPLICATION_FORM_URLENCODED).param("schema", "json"))
                .andExpect(jsonPath("$.returnCode").value("701"));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM waybill").query(Long.class).single()).isZero();

        subscribeOk("yuantong", "YT0000000003");
        // 还在监控中，再订阅算重复
        subscribe(subscribeParam("yuantong", "YT0000000003", KEY, RECEIVER.url() + "?again=1", SALT, "4"))
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.returnCode").value("501"))
                .andExpect(jsonPath("$.message").value("重复订阅"));
        assertThat(jdbc.sql("SELECT callback_url FROM waybill").query(String.class).single()).isEqualTo(RECEIVER.url());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM push_task").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void subscribedWaybillPushesFullSignedTracesAtEachAutoStepUntilSigned() throws Exception {
        subscribeOk("shunfeng", "SF0000000001");
        // 订阅接口本身不推送，由定时任务推
        assertThat(RECEIVER.received()).isEmpty();

        scheduler.tick();
        assertThat(RECEIVER.received()).hasSize(1);
        CallbackReceiver.Push first = RECEIVER.last();
        assertThat(first.sign()).isEqualTo(Kuaidi100Sign.push(first.param(), SALT)).matches("[0-9A-F]{32}");
        JsonNode param = json.readTree(first.param());
        assertThat(param.get("status").asString()).isEqualTo("polling");
        assertThat(param.get("billstatus").asString()).isEqualTo("got");
        assertThat(param.get("lastResult").get("com").asString()).isEqualTo("shunfeng");
        assertThat(param.get("lastResult").get("nu").asString()).isEqualTo("SF0000000001");
        assertThat(param.get("lastResult").get("state").asString()).isEqualTo("1");
        assertThat(param.get("lastResult").get("ischeck").asString()).isEqualTo("0");
        assertThat(param.get("lastResult").get("data").size()).isEqualTo(1);

        // 不到间隔不推进
        elapse(Duration.ofSeconds(30));
        assertThat(RECEIVER.received()).hasSize(1);

        // 之后每过一个间隔走一步，每步推送全量轨迹（最新在前）
        String[] codes = {"0", "1001", "5", "301"};
        elapse(Duration.ofSeconds(31));
        for (int i = 0; i < codes.length; i++) {
            if (i > 0) {
                elapse(STEP);
            }
            assertThat(RECEIVER.received()).hasSize(i + 2);
            JsonNode pushed = lastPushParam();
            JsonNode result = pushed.get("lastResult");
            assertThat(result.get("state").asString()).isEqualTo(codes[i]);
            assertThat(result.get("data").size()).isEqualTo(i + 2);
            assertThat(result.get("data").get(0).get("statusCode").asString()).isEqualTo(codes[i]);
            assertThat(result.get("data").get(i + 1).get("statusCode").asString()).isEqualTo("1");
            assertThat(RECEIVER.last().sign()).isEqualTo(Kuaidi100Sign.push(RECEIVER.last().param(), SALT));
            boolean signed = codes[i].equals("301");
            assertThat(pushed.get("status").asString()).isEqualTo(signed ? "shutdown" : "polling");
            assertThat(result.get("ischeck").asString()).isEqualTo(signed ? "1" : "0");
        }

        // 签收后结束：不再推进、不再推送
        elapse(STEP);
        elapse(STEP);
        assertThat(RECEIVER.received()).hasSize(5);
        long id = waybillId("shunfeng", "SF0000000001");
        assertThat(jdbc.sql("SELECT monitor_status FROM waybill WHERE id = ?").param(id).query(String.class).single()).isEqualTo("shutdown");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM push_log WHERE waybill_id = ? AND success = 1").param(id).query(Long.class).single()).isEqualTo(5);

        // 实时查询的结果与最后一次推送的 lastResult 完全一致
        String body = query(queryParam("shunfeng", "SF0000000001", "4")).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(body)).isEqualTo(lastPushParam().get("lastResult"));

        // 已结束的运单可以重新订阅（快递 100：收到 shutdown 后可再次提交），马上推一次当前结果
        subscribeOk("shunfeng", "SF0000000001");
        scheduler.tick();
        assertThat(RECEIVER.received()).hasSize(6);
        assertThat(lastPushParam().get("status").asString()).isEqualTo("shutdown");
    }

    @Test
    void pushWithoutSaltCarriesNoSign() throws Exception {
        subscribe(subscribeParam("ems", "EMS000000001", KEY, RECEIVER.url(), null, "")).andExpect(jsonPath("$.result").value(true));
        scheduler.tick();

        assertThat(RECEIVER.received()).hasSize(1);
        assertThat(RECEIVER.last().sign()).isNull();
        JsonNode trace = lastPushParam().get("lastResult").get("data").get(0);
        // 订阅时没开 resultv2：推送里也没有状态名称和行政区域
        assertThat(trace.has("status")).isFalse();
        assertThat(trace.has("areaName")).isFalse();
        assertThat(trace.get("context").asString()).isEqualTo(TrackState.COLLECTED.defaultContext());
    }

    @Test
    void failedPushIsRetriedAfterThirtyMinutesAndAbandonedAfterThreeFailures() throws Exception {
        RECEIVER.respond(500, "{\"result\":false,\"returnCode\":\"500\",\"message\":\"服务器错误\"}");
        subscribeOk("yunda", "YD0000000001");
        long id = waybillId("yunda", "YD0000000001");
        // 关掉自动推进，只看重试
        jdbc.sql("UPDATE waybill SET auto_advance = 0, next_advance_at = NULL WHERE id = ?").param(id).update();

        scheduler.tick();
        assertThat(RECEIVER.received()).hasSize(1);
        assertThat(taskStatus(id)).isEqualTo("PENDING");

        // 30 分钟内不重试
        elapse(RETRY.minusMinutes(1));
        assertThat(RECEIVER.received()).hasSize(1);
        elapse(Duration.ofMinutes(1));
        assertThat(RECEIVER.received()).hasSize(2);
        // 重试的内容和签名与第一次完全相同
        assertThat(RECEIVER.received().get(1)).isEqualTo(RECEIVER.received().get(0));

        // HTTP 200 但 result=false 同样算失败；第 3 次失败后放弃
        RECEIVER.respond(200, "{\"result\":false,\"returnCode\":\"500\",\"message\":\"处理失败\"}");
        elapse(RETRY);
        assertThat(RECEIVER.received()).hasSize(3);
        assertThat(taskStatus(id)).isEqualTo("ABANDONED");
        elapse(RETRY);
        elapse(RETRY);
        assertThat(RECEIVER.received()).hasSize(3);

        assertThat(jdbc.sql("SELECT attempt FROM push_log WHERE waybill_id = ? ORDER BY id").param(id).query(Integer.class).list())
                .containsExactly(1, 2, 3);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM push_log WHERE waybill_id = ? AND success = 1").param(id).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT error FROM push_log WHERE waybill_id = ? ORDER BY id").param(id).query(String.class).list())
                .containsExactly("回调地址返回 HTTP 500", "回调地址返回 HTTP 500", "响应体不是 {\"result\":true,...}");

        // 下一次轨迹更新时照常推送
        RECEIVER.respond(200, CallbackReceiver.OK_BODY);
        mvc.perform(post("/api/waybills/yunda/YD0000000001/advance").param("state", "0")).andExpect(status().isOk());
        assertThat(RECEIVER.received()).hasSize(4);
        assertThat(taskStatus(id)).isEqualTo("SUCCESS");
        assertThat(lastPushParam().get("lastResult").get("data").size()).isEqualTo(2);
    }

    @Test
    void newerPushSupersedesAPushWaitingForRetryAndUnreachableCallbackIsAFailure() throws Exception {
        // 回调地址连不上
        subscribe(subscribeParam("shentong", "ST0000000001", KEY, "http://127.0.0.1:1/callback", SALT, "4"))
                .andExpect(jsonPath("$.result").value(true));
        long id = waybillId("shentong", "ST0000000001");
        scheduler.tick();
        assertThat(jdbc.sql("SELECT success FROM push_log WHERE waybill_id = ?").param(id).query(Boolean.class).single()).isFalse();
        assertThat(jdbc.sql("SELECT error FROM push_log WHERE waybill_id = ?").param(id).query(String.class).single()).startsWith("请求失败");
        assertThat(taskStatus(id)).isEqualTo("PENDING");

        // 重试之前轨迹更新了：旧推送作废，只推新的全量轨迹
        elapse(STEP);
        assertThat(jdbc.sql("SELECT status FROM push_task WHERE waybill_id = ? ORDER BY id").param(id).query(String.class).list())
                .containsExactly("SUPERSEDED", "PENDING");
        // 被取代的推送不再重试，只重试新的那条
        jdbc.sql("UPDATE waybill SET auto_advance = 0, next_advance_at = NULL WHERE id = ?").param(id).update();
        elapse(RETRY);
        assertThat(jdbc.sql("SELECT t.status, COUNT(l.id) AS requests FROM push_task t LEFT JOIN push_log l ON l.task_id = t.id "
                        + "WHERE t.waybill_id = ? GROUP BY t.id, t.status ORDER BY t.id").param(id)
                .query((rs, i) -> rs.getString("status") + ":" + rs.getInt("requests")).list())
                .containsExactly("SUPERSEDED:1", "PENDING:2");
    }

    @Test
    void pageAdvancesManuallyToReturningAndRejectedAndPushesEachTime() throws Exception {
        subscribeOk("jd", "JD0000000001");
        scheduler.tick();
        long id = waybillId("jd", "JD0000000001");

        // 手动推进到「退回」：马上推送，自动推进关闭
        mvc.perform(post("/waybills/" + id + "/advance").param("state", "6"))
                .andExpect(status().isSeeOther())
                .andExpect(header().string("Location", containsString("/?id=" + id)));
        assertThat(RECEIVER.received()).hasSize(2);
        JsonNode returning = lastPushParam();
        assertThat(returning.get("status").asString()).isEqualTo("polling");
        assertThat(returning.get("lastResult").get("state").asString()).isEqualTo("6");
        assertThat(returning.get("lastResult").get("data").get(0).get("status").asString()).isEqualTo("退回");
        assertThat(returning.get("lastResult").get("data").size()).isEqualTo(2);
        assertThat(RECEIVER.last().sign()).isEqualTo(Kuaidi100Sign.push(RECEIVER.last().param(), SALT));
        assertThat(jdbc.sql("SELECT auto_advance FROM waybill WHERE id = ?").param(id).query(Boolean.class).single()).isFalse();
        elapse(STEP);
        elapse(STEP);
        assertThat(RECEIVER.received()).hasSize(2);
        // 退回状态下不能直接开自动推进
        mvc.perform(post("/waybills/" + id + "/auto").param("enabled", "true")).andExpect(status().isSeeOther());
        assertThat(jdbc.sql("SELECT auto_advance FROM waybill WHERE id = ?").param(id).query(Boolean.class).single()).isFalse();

        // 手动推进到「拒签」（高级状态 14，属于退签）：运单结束，推送 shutdown
        mvc.perform(post("/waybills/" + id + "/advance").param("state", "14").param("context", "收件人拒收 <b>已退回</b>"))
                .andExpect(status().isSeeOther());
        assertThat(RECEIVER.received()).hasSize(3);
        JsonNode rejected = lastPushParam();
        assertThat(rejected.get("status").asString()).isEqualTo("shutdown");
        assertThat(rejected.get("lastResult").get("state").asString()).isEqualTo("14");
        assertThat(rejected.get("lastResult").get("ischeck").asString()).isEqualTo("0");
        assertThat(rejected.get("lastResult").get("data").get(0).get("context").asString()).isEqualTo("收件人拒收 <b>已退回</b>");
        assertThat(rejected.get("lastResult").get("data").get(0).get("statusCode").asString()).isEqualTo("14");

        // 结束后不能再推进
        mvc.perform(post("/waybills/" + id + "/advance").param("state", "301")).andExpect(status().isSeeOther());
        mvc.perform(post("/api/waybills/jd/JD0000000001/advance").param("state", "301")).andExpect(status().isConflict());
        assertThat(RECEIVER.received()).hasSize(3);
        assertThat(jdbc.sql("SELECT state_code FROM waybill WHERE id = ?").param(id).query(String.class).single()).isEqualTo("14");

        // 重发推送：监控状态 updateall，内容是当前的全量轨迹
        mvc.perform(post("/waybills/" + id + "/resend")).andExpect(status().isSeeOther());
        assertThat(RECEIVER.received()).hasSize(4);
        assertThat(lastPushParam().get("status").asString()).isEqualTo("updateall");
        assertThat(lastPushParam().get("lastResult")).isEqualTo(rejected.get("lastResult"));

        // 页面：列表、轨迹、推送记录都在，用户输入被转义
        mvc.perform(get("/").param("id", Long.toString(id)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("京东物流")))
                .andExpect(content().string(containsString("JD0000000001")))
                .andExpect(content().string(containsString(RECEIVER.url())))
                .andExpect(content().string(containsString("拒签")))
                .andExpect(content().string(containsString("轨迹明细（3 条")))
                .andExpect(content().string(containsString("推送记录（4 次请求")))
                .andExpect(content().string(containsString("手动重发")))
                .andExpect(content().string(containsString("收件人拒收 &lt;b&gt;已退回&lt;/b&gt;")))
                .andExpect(content().string(not(containsString("<b>已退回</b>"))))
                // 已结束：没有手动推进表单
                .andExpect(content().string(not(containsString("手动推进</button>"))));
    }

    @Test
    void pageAdvancesManuallyToSignedAndKeepsAutoAdvanceWithinTheSequence() throws Exception {
        subscribeOk("yuantong", "YT0000000005");
        scheduler.tick();
        long id = waybillId("yuantong", "YT0000000005");

        mvc.perform(get("/").param("id", Long.toString(id)))
                .andExpect(content().string(containsString("手动推进</button>")))
                .andExpect(content().string(containsString("关闭自动推进")))
                .andExpect(content().string(containsString("重发推送")));

        // 手动跳到「派件」：仍在自动序列里，自动推进接着走到签收
        mvc.perform(post("/waybills/" + id + "/advance").param("state", "5")).andExpect(status().isSeeOther());
        assertThat(RECEIVER.received()).hasSize(2);
        assertThat(jdbc.sql("SELECT auto_advance FROM waybill WHERE id = ?").param(id).query(Boolean.class).single()).isTrue();
        elapse(STEP);
        assertThat(RECEIVER.received()).hasSize(3);
        assertThat(lastPushParam().get("lastResult").get("state").asString()).isEqualTo("301");
        assertThat(lastPushParam().get("status").asString()).isEqualTo("shutdown");

        // 另一个运单：关掉自动推进后手动签收
        subscribeOk("yuantong", "YT0000000006");
        scheduler.tick();
        long other = waybillId("yuantong", "YT0000000006");
        mvc.perform(post("/waybills/" + other + "/auto").param("enabled", "false")).andExpect(status().isSeeOther());
        elapse(STEP);
        elapse(STEP);
        assertThat(jdbc.sql("SELECT state_code FROM waybill WHERE id = ?").param(other).query(String.class).single()).isEqualTo("1");
        int before = RECEIVER.received().size();
        mvc.perform(post("/waybills/" + other + "/advance").param("state", "SIGNED")).andExpect(status().isSeeOther());
        assertThat(RECEIVER.received()).hasSize(before + 1);
        assertThat(lastPushParam().get("lastResult").get("nu").asString()).isEqualTo("YT0000000006");
        assertThat(lastPushParam().get("lastResult").get("ischeck").asString()).isEqualTo("1");
        assertThat(lastPushParam().get("lastResult").get("data").size()).isEqualTo(2);

        // 状态不正确、运单不存在：跳回页面并提示，不产生轨迹
        mvc.perform(post("/waybills/" + other + "/advance").param("state", "nope")).andExpect(status().isSeeOther());
        mvc.perform(post("/waybills/999999/advance").param("state", "5")).andExpect(status().isSeeOther());
        mvc.perform(post("/waybills/999999/resend")).andExpect(status().isSeeOther());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM waybill_trace WHERE waybill_id = ?").param(other).query(Long.class).single()).isEqualTo(2);
    }

    @Test
    void pageListsWaybillsFiltersByNumberAndEscapesInput() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(content().string(containsString("还没有运单")));

        subscribeOk("zhongtong", "ZT0000000007");
        query(queryParam("debangkuaidi", "DB0000000008", ""));

        mvc.perform(get("/"))
                .andExpect(content().string(containsString("ZT0000000007")))
                .andExpect(content().string(containsString("中通快递")))
                .andExpect(content().string(containsString("DB0000000008")))
                .andExpect(content().string(containsString("未订阅")))
                .andExpect(content().string(containsString("2 个运单")))
                .andExpect(content().string(containsString("在左边选一个运单")));
        mvc.perform(get("/").param("q", "ZT00"))
                .andExpect(content().string(containsString("ZT0000000007")))
                .andExpect(content().string(not(containsString("DB0000000008"))));
        mvc.perform(get("/").param("q", "\"><script>alert(1)</script>").param("notice", "<img src=x>"))
                .andExpect(content().string(containsString("没有匹配的运单")))
                .andExpect(content().string(not(containsString("<script>alert(1)</script>"))))
                .andExpect(content().string(not(containsString("<img src=x>"))));

        // 未订阅的运单：可以手动推进，但不推送，也没有重发按钮
        long unsubscribed = waybillId("debangkuaidi", "DB0000000008");
        mvc.perform(post("/waybills/" + unsubscribed + "/advance").param("state", "2")).andExpect(status().isSeeOther());
        assertThat(RECEIVER.received()).isEmpty();
        mvc.perform(get("/").param("id", Long.toString(unsubscribed)))
                .andExpect(content().string(containsString("疑难")))
                .andExpect(content().string(containsString("运单未订阅，不会推送")))
                .andExpect(content().string(not(containsString("重发推送</button>"))));
        mvc.perform(post("/api/waybills/debangkuaidi/DB0000000008/resend")).andExpect(status().isConflict());
    }

    @Test
    void jsonApiExposesWaybillTracesAndPushes() throws Exception {
        subscribeOk("jtexpress", "JT0000000001");
        scheduler.tick();

        mvc.perform(get("/api/waybills").param("num", "JT00"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].com").value("jtexpress"))
                .andExpect(jsonPath("$[0].state").value("1"))
                .andExpect(jsonPath("$[0].subscribed").value(true));
        mvc.perform(post("/api/waybills/jtexpress/JT0000000001/advance").param("state", "2").param("context", "无法联系收件人"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.waybill.state").value("2"))
                .andExpect(jsonPath("$.waybill.stateName").value("疑难"))
                .andExpect(jsonPath("$.waybill.autoAdvance").value(false))
                .andExpect(jsonPath("$.traces.length()").value(2))
                .andExpect(jsonPath("$.traces[0].context").value("无法联系收件人"))
                .andExpect(jsonPath("$.pushes.length()").value(2))
                .andExpect(jsonPath("$.pushes[0].trigger").value("MANUAL"))
                .andExpect(jsonPath("$.pushes[0].status").value("SUCCESS"))
                .andExpect(jsonPath("$.pushes[1].trigger").value("SUBSCRIBE"))
                .andExpect(jsonPath("$.pushLogs.length()").value(2))
                .andExpect(jsonPath("$.pushLogs[0].success").value(true))
                .andExpect(jsonPath("$.pushLogs[0].httpStatus").value(200));
        mvc.perform(get("/api/waybills/jtexpress/JT0000000001")).andExpect(jsonPath("$.traces.length()").value(2));
        mvc.perform(get("/api/waybills/jtexpress/NOPE00000")).andExpect(status().isNotFound());
        mvc.perform(post("/api/waybills/jtexpress/JT0000000001/advance").param("state", "abc")).andExpect(status().isBadRequest());
        assertThat(RECEIVER.received()).hasSize(2);
    }
}
