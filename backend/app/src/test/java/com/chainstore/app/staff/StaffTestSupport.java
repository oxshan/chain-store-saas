package com.chainstore.app.staff;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.app.support.RecordingSmsConfig;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 员工登录 / 权限测试的公共部分。商户、门店、员工直接写库造数据（登录、员工管理本身走真实接口）；
 * 各测试用自己的商户 ID 段和随机手机号，互不干扰。
 */
@Import(RecordingSmsConfig.class)
abstract class StaffTestSupport extends IntegrationTest {

    static final String PASSWORD = "Passw0rd!";
    private static final AtomicLong SEQ = new AtomicLong(ThreadLocalRandom.current().nextLong(1_000_000L, 9_000_000L) * 1000);

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    RecordingSmsConfig.Recorder sms;
    @Autowired
    StringRedisTemplate redis;

    static long nextId() {
        return SEQ.incrementAndGet();
    }

    static String randomPhone() {
        return "137" + String.format("%08d", ThreadLocalRandom.current().nextInt(100_000_000));
    }

    /** 新的测试商户（正常营业、连锁）。 */
    long newMerchant() {
        long merchantId = nextId();
        ensureMerchant(merchantId);
        return merchantId;
    }

    long newStore(long merchantId, String name) {
        long id = nextId();
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled, status, created_at, updated_at)
                VALUES (?, ?, 'STORE', 0, ?, ?, 1, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, merchantId, name, "S" + id).update();
        return id;
    }

    /** 员工账号；password 为 null 表示未设置密码。已存在（同手机号）时返回原账号。 */
    long account(String phone, String name, String password) {
        Long existing = jdbc.sql("SELECT id FROM auth_staff_account WHERE phone = ?").param(phone).query(Long.class).optional().orElse(null);
        if (existing != null) {
            return existing;
        }
        long id = nextId();
        jdbc.sql("""
                INSERT INTO auth_staff_account (id, phone, password_hash, name, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, phone, password == null ? null : encoder.encode(password), name).update();
        return id;
    }

    /** 把账号加为商户员工，返回员工 ID。店长、店员按 storeIds 分配门店。 */
    long staff(long merchantId, long accountId, String role, long... storeIds) {
        long id = nextId();
        boolean all = role.equals("OWNER") || role.equals("ADMIN");
        jdbc.sql("""
                INSERT INTO auth_merchant_staff (id, merchant_id, account_id, role, all_locations, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, merchantId, accountId, role, all).update();
        for (long storeId : storeIds) {
            jdbc.sql("""
                    INSERT INTO auth_staff_location_relation (id, merchant_id, staff_id, location_id, created_at, updated_at)
                    VALUES (?, ?, ?, ?, NOW(3), NOW(3))
                    """).params(nextId(), merchantId, id, storeId).update();
        }
        return id;
    }

    /** 新账号（有密码）加为商户员工，并用密码登录拿到 token（"Bearer ..."）。 */
    String loginAs(long merchantId, String role, long... storeIds) throws Exception {
        String phone = randomPhone();
        staff(merchantId, account(phone, "员工" + phone.substring(7), PASSWORD), role, storeIds);
        return bearer(data(passwordLogin(phone, PASSWORD)).get("session"));
    }

    ResultActions passwordLogin(String phone, String password) throws Exception {
        return mvc.perform(json(post("/api/merchant/v1/auth/login"),
                "{\"phone\":\"%s\",\"password\":\"%s\"}".formatted(phone, password)));
    }

    /** 获取员工登录验证码（每次换一个 IP，不占用 IP 额度；清掉 60 秒发送间隔），返回收到的验证码；没发出短信时返回 null。 */
    String requestCode(String phone) throws Exception {
        redis.delete("sms:cooldown:STAFF_LOGIN:" + phone);
        long n = SEQ.incrementAndGet();
        int before = sms.to(phone).size();
        data(mvc.perform(json(post("/api/merchant/v1/auth/sms-code"),
                "{\"phone\":\"%s\"}".formatted(phone)).with(request -> {
                    request.setRemoteAddr("10.20." + (n >> 8 & 0xff) + "." + (n & 0xff));
                    return request;
                })));
        return sms.to(phone).size() > before ? sms.lastCode(phone) : null;
    }

    ResultActions smsLogin(String phone, String code) throws Exception {
        return mvc.perform(json(post("/api/merchant/v1/auth/login-by-sms"),
                "{\"phone\":\"%s\",\"code\":\"%s\"}".formatted(phone, code)));
    }

    static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    static MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", token);
    }

    JsonNode data(ResultActions actions) throws Exception {
        String body = actions.andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("data");
    }

    static String bearer(JsonNode session) {
        return "Bearer " + session.get("token").asString();
    }

    static String id(long value) {
        return Long.toString(value);
    }
}
