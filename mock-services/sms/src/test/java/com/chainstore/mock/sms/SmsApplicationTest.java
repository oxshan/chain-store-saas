package com.chainstore.mock.sms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.mock.sms.service.SignatureVerifier;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

/** 真实 MySQL（Testcontainers）上的完整流程：签名校验、存储、查询接口、查看页。 */
@SpringBootTest(properties = {
    "mock-sms.app-key=test-key",
    "mock-sms.app-secret=" + SmsApplicationTest.SECRET
})
@AutoConfigureMockMvc
class SmsApplicationTest {

    static final String SECRET = "test-secret-0123456789abcdef";
    private static final String KEY = "test-key";

    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withDatabaseName("mock_sms")
            .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci");

    static {
        MYSQL.start();
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;

    @BeforeEach
    void cleanUp() {
        jdbc.sql("DELETE FROM sms_message").update();
    }

    private MockHttpServletRequestBuilder signed(String body, String secret, long timestamp) {
        String ts = Long.toString(timestamp);
        String nonce = UUID.randomUUID().toString();
        return post("/sms/send").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-App-Key", KEY)
                .header("X-Timestamp", ts)
                .header("X-Nonce", nonce)
                .header("X-Signature", SignatureVerifier.sign(secret, KEY, ts, nonce, body.getBytes(StandardCharsets.UTF_8)));
    }

    private String send(String phone, String code) throws Exception {
        String body = "{\"phone\":\"" + phone + "\",\"templateCode\":\"LOGIN_CODE\",\"params\":{\"code\":\"" + code + "\",\"minutes\":5}}";
        MvcResult result = mvc.perform(signed(body, SECRET, System.currentTimeMillis()))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("messageId").asString();
    }

    @Test
    void healthCheckIsUp() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void sendStoresTheRenderedMessageAndReturnsAMessageId() throws Exception {
        String messageId = send("13800000001", "246810");

        assertThat(messageId).matches("[0-9a-f]{32}");
        assertThat(jdbc.sql("SELECT content FROM sms_message WHERE message_id = ?").param(messageId).query(String.class).single())
                .isEqualTo("【连锁商城】您的登录验证码是 246810，5 分钟内有效，请勿泄露给他人。");
        mvc.perform(get("/api/messages/latest").param("phone", "13800000001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messageId").value(messageId))
                .andExpect(jsonPath("$.phone").value("13800000001"))
                .andExpect(jsonPath("$.templateCode").value("LOGIN_CODE"))
                .andExpect(jsonPath("$.content").value(containsString("246810")));
    }

    @Test
    void unknownTemplateIsStoredWithItsParams() throws Exception {
        String body = "{\"phone\":\"13800000002\",\"templateCode\":\"SHIP_NOTICE\",\"params\":{\"orderNo\":\"A1\"}}";
        mvc.perform(signed(body, SECRET, System.currentTimeMillis())).andExpect(status().isOk());

        mvc.perform(get("/api/messages/latest").param("phone", "13800000002"))
                .andExpect(jsonPath("$.content").value("[SHIP_NOTICE] {orderNo=A1}"));
    }

    @Test
    void rejectsMissingWrongOrExpiredSignatures() throws Exception {
        String body = "{\"phone\":\"13800000003\",\"templateCode\":\"LOGIN_CODE\",\"params\":{\"code\":\"111111\"}}";
        long now = System.currentTimeMillis();

        // 没有签名头
        mvc.perform(post("/sms/send").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SIGNATURE_INVALID"));
        // 密钥不对
        mvc.perform(signed(body, "another-secret-0123456789abcdef", now))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("签名不正确"));
        // AppKey 不对
        mvc.perform(signed(body, SECRET, now).header("X-App-Key", "someone-else"))
                .andExpect(status().isUnauthorized());
        // 时间戳超出 5 分钟（重放）
        mvc.perform(signed(body, SECRET, now - 6 * 60_000))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("时间戳已过期"));
        mvc.perform(signed(body, SECRET, now + 6 * 60_000)).andExpect(status().isUnauthorized());
        // 签名后请求体被改
        String ts = Long.toString(now);
        String signature = SignatureVerifier.sign(SECRET, KEY, ts, "n1", body.getBytes(StandardCharsets.UTF_8));
        mvc.perform(post("/sms/send").contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("13800000003", "13800000009"))
                        .header("X-App-Key", KEY).header("X-Timestamp", ts).header("X-Nonce", "n1").header("X-Signature", signature))
                .andExpect(status().isUnauthorized());

        assertThat(jdbc.sql("SELECT COUNT(*) FROM sms_message").query(Long.class).single()).isZero();
    }

    @Test
    void rejectsInvalidBodiesWithCorrectSignature() throws Exception {
        long now = System.currentTimeMillis();
        mvc.perform(signed("not json", SECRET, now)).andExpect(status().isBadRequest());
        mvc.perform(signed("[]", SECRET, now)).andExpect(status().isBadRequest());
        mvc.perform(signed("{\"phone\":\"abc\",\"templateCode\":\"LOGIN_CODE\"}", SECRET, now))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("phone 不正确"));
        mvc.perform(signed("{\"phone\":\"13800000004\"}", SECRET, now))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("templateCode 不正确"));
        mvc.perform(signed("{\"phone\":\"13800000004\",\"templateCode\":\"X\",\"params\":{\"a\":{\"b\":1}}}", SECRET, now))
                .andExpect(status().isBadRequest());

        assertThat(jdbc.sql("SELECT COUNT(*) FROM sms_message").query(Long.class).single()).isZero();
    }

    @Test
    void listIsNewestFirstFilterableByPhoneAndCappedAt200() throws Exception {
        for (int i = 0; i < 205; i++) {
            jdbc.sql("INSERT INTO sms_message (message_id, phone, template_code, params, content, created_at) "
                            + "VALUES (?, ?, 'LOGIN_CODE', '{}', ?, NOW(3))")
                    .params(String.format("%032d", i), i % 5 == 0 ? "13900000000" : "13900000001", "内容 " + i).update();
        }

        mvc.perform(get("/api/messages"))
                .andExpect(jsonPath("$.length()").value(200))
                .andExpect(jsonPath("$[0].content").value("内容 204"))
                .andExpect(jsonPath("$[199].content").value("内容 5"));
        mvc.perform(get("/api/messages").param("phone", "13900000000").param("limit", "3"))
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].content").value("内容 200"))
                .andExpect(jsonPath("$[2].content").value("内容 190"));
        mvc.perform(get("/api/messages").param("limit", "100000")).andExpect(jsonPath("$.length()").value(200));
        mvc.perform(get("/api/messages/latest").param("phone", "13700000000")).andExpect(status().isNotFound());
    }

    @Test
    void inboxPageShowsMessagesFiltersByPhoneAndEscapesHtml() throws Exception {
        send("13800000005", "135790");
        send("13800000006", "<script>alert(1)</script>");

        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("13800000005")))
                .andExpect(content().string(containsString("135790")))
                .andExpect(content().string(containsString("&lt;script&gt;alert(1)&lt;/script&gt;")))
                .andExpect(content().string(not(containsString("<script>alert(1)</script>"))));
        mvc.perform(get("/").param("phone", "13800000005"))
                .andExpect(content().string(containsString("135790")))
                .andExpect(content().string(not(containsString("13800000006"))));
        mvc.perform(get("/").param("phone", "\"><b>x"))
                .andExpect(content().string(containsString("这个手机号还没有收到短信")))
                .andExpect(content().string(not(containsString("\"><b>x"))));
    }

    @Test
    void allFiveNotificationTemplatesRenderExpectedContent() throws Exception {
        long now = System.currentTimeMillis();
        mvc.perform(signed("{\"phone\":\"13800000101\",\"templateCode\":\"PICKUP_ORDER_PAID\","
                        + "\"params\":{\"storeName\":\"静安店\",\"pickupTime\":\"12-16 14:00\",\"pickupCode\":\"824190\"}}",
                SECRET, now)).andExpect(status().isOk());
        mvc.perform(get("/api/messages/latest").param("phone", "13800000101"))
                .andExpect(jsonPath("$.content").value(containsString("静安店")))
                .andExpect(jsonPath("$.content").value(containsString("12-16 14:00")))
                .andExpect(jsonPath("$.content").value(containsString("824190")));

        mvc.perform(signed("{\"phone\":\"13800000102\",\"templateCode\":\"PICKUP_REMINDER\","
                        + "\"params\":{\"storeName\":\"静安店\",\"pickupTime\":\"12-16 14:00\",\"pickupCode\":\"824190\"}}",
                SECRET, now)).andExpect(status().isOk());
        mvc.perform(get("/api/messages/latest").param("phone", "13800000102"))
                .andExpect(jsonPath("$.content").value(containsString("提醒")))
                .andExpect(jsonPath("$.content").value(containsString("824190")));

        mvc.perform(signed("{\"phone\":\"13800000103\",\"templateCode\":\"EXPRESS_SHIPPED\","
                        + "\"params\":{\"companyName\":\"顺丰速运\",\"waybillNo\":\"SF1234567890\"}}",
                SECRET, now)).andExpect(status().isOk());
        mvc.perform(get("/api/messages/latest").param("phone", "13800000103"))
                .andExpect(jsonPath("$.content").value(containsString("顺丰速运")))
                .andExpect(jsonPath("$.content").value(containsString("SF1234567890")));

        mvc.perform(signed("{\"phone\":\"13800000104\",\"templateCode\":\"PICKUP_VERIFIED\","
                        + "\"params\":{\"storeName\":\"静安店\",\"verifiedTime\":\"12-16 14:15\"}}",
                SECRET, now)).andExpect(status().isOk());
        mvc.perform(get("/api/messages/latest").param("phone", "13800000104"))
                .andExpect(jsonPath("$.content").value(containsString("静安店")))
                .andExpect(jsonPath("$.content").value(containsString("12-16 14:15")));

        mvc.perform(signed("{\"phone\":\"13800000105\",\"templateCode\":\"REFUND_SUCCEEDED\","
                        + "\"params\":{\"amount\":\"88.50\"}}",
                SECRET, now)).andExpect(status().isOk());
        mvc.perform(get("/api/messages/latest").param("phone", "13800000105"))
                .andExpect(jsonPath("$.content").value(containsString("88.50")));
    }
}
