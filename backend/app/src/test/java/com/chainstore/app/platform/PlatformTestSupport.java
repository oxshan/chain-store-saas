package com.chainstore.app.platform;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.app.support.RecordingSmsConfig;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 平台 / 商户管理测试的公共部分：造数据都走真实接口，各测试用随机手机号，互不干扰。 */
@Import(RecordingSmsConfig.class)
abstract class PlatformTestSupport extends IntegrationTest {

    /** {@link #platformToken()} 里的平台管理员 ID */
    static final long ADMIN_ID = 1L;
    private static final AtomicLong SEQ = new AtomicLong(System.nanoTime() % 100_000);

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @Autowired
    RecordingSmsConfig.Recorder sms;
    @Autowired
    private Clock clock;

    static final String PROGRESS = "/api/mall/v1/merchant-applications/status-query";
    static final String SMS_CODE = "/api/mall/v1/merchant-applications/sms-code";

    /** 申请人获取查询进度用的验证码（每次用不同的 IP，各测试互不占用 IP 额度），返回收到的验证码。 */
    String requestProgressCode(String phone) throws Exception {
        long n = SEQ.incrementAndGet();
        data(mvc.perform(jsonBody(post(SMS_CODE), "{\"contactPhone\":\"" + phone + "\"}").with(request -> {
            request.setRemoteAddr("10.9." + (n >> 8 & 0xff) + "." + (n & 0xff));
            return request;
        })));
        return sms.lastCode(phone);
    }

    /** 申请人通过短信验证码后查询进度。 */
    ResultActions queryProgress(String phone) throws Exception {
        return mvc.perform(jsonBody(post(PROGRESS),
                "{\"contactPhone\":\"%s\",\"code\":\"%s\"}".formatted(phone, requestProgressCode(phone))));
    }

    static String randomPhone() {
        return "139" + String.format("%08d", ThreadLocalRandom.current().nextInt(100_000_000));
    }

    static String unique(String prefix) {
        return prefix + SEQ.incrementAndGet();
    }

    String oneYearLater() {
        return oneYearLater(0);
    }

    String oneYearLater(int second) {
        ZoneOffset offset = ZoneOffset.ofHours(8);
        return LocalDate.now(clock.withZone(offset)).plusYears(1).atTime(16, 30, second)
                .atOffset(offset).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    ResultActions asPlatform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", platformToken()));
    }

    static MockHttpServletRequestBuilder jsonBody(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    JsonNode data(ResultActions actions) throws Exception {
        String body = actions.andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("data");
    }

    long createPlan(String name, int maxStores, int maxProducts) throws Exception {
        JsonNode plan = data(asPlatform(jsonBody(post("/api/platform/v1/plans"),
                "{\"name\":\"%s\",\"maxStores\":%d,\"maxProducts\":%d}".formatted(name, maxStores, maxProducts))));
        return Long.parseLong(plan.get("id").asString());
    }

    static String applicationJson(String phone, String shopName, String mode, String licenseKey) {
        return """
                {"companyName":"上海青禾餐饮管理有限公司","licenseNo":"91310106MA1FY8821X","licenseFileKey":%s,
                 "contactName":"许清禾","contactPhone":"%s","shopName":"%s","businessMode":"%s"}
                """.formatted(licenseKey == null ? "null" : "\"" + licenseKey + "\"", phone, shopName, mode);
    }

    /** 取一个营业执照直传地址，返回其中的 key（测试环境的对象存储只做本地签名，不真的上传）。 */
    String licenseKey() throws Exception {
        return data(mvc.perform(jsonBody(post("/api/mall/v1/merchant-applications/license-upload-url"),
                "{\"contentType\":\"image/jpeg\",\"size\":204800}"))).get("key").asString();
    }

    long submitApplication(String phone, String shopName, String mode) throws Exception {
        JsonNode result = data(mvc.perform(jsonBody(post("/api/mall/v1/merchant-applications"),
                applicationJson(phone, shopName, mode, licenseKey()))));
        return Long.parseLong(result.get("id").asString());
    }

    /** 提交并审核通过一个入驻申请，返回 {merchantId, shopCode}。 */
    JsonNode openMerchant(String phone, String shopName, String mode, long planId) throws Exception {
        long applicationId = submitApplication(phone, shopName, mode);
        return data(asPlatform(jsonBody(post("/api/platform/v1/merchant-applications/" + applicationId + "/approve"),
                "{\"planId\":\"%d\",\"planExpireAt\":\"%s\"}".formatted(planId, oneYearLater()))));
    }

    /** 走审核流程开的商户：直接给它的老板（审核通过时创建的员工）签发商户后台 token，省去登录步骤（登录本身见 StaffLoginTest）。 */
    String ownerTokenOf(long merchantId) {
        long staffId = jdbc.sql("SELECT id FROM auth_merchant_staff WHERE merchant_id = ? AND role = 'OWNER'")
                .param(merchantId).query(Long.class).single();
        return "Bearer " + tokens.issue(com.chainstore.common.security.LoginUser.merchant(staffId, merchantId, "OWNER"));
    }

    /** 保证 {@link #platformToken()} 对应的管理员在库里，操作记录里才能显示操作人姓名。 */
    void ensureAdmin() {
        jdbc.sql("""
                INSERT IGNORE INTO plat_admin (id, username, password_hash, name, status, created_at, updated_at)
                VALUES (?, 'fixture_admin', 'x', '测试管理员', 'ACTIVE', NOW(3), NOW(3))
                """).param(ADMIN_ID).update();
    }
}
