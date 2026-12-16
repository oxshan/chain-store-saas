package com.chainstore.app.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/** 入驻申请 → 审核：提交、进度查询、驳回与重新提交、审核通过后自动开通。 */
class MerchantOnboardingTest extends PlatformTestSupport {

    private static final String APPLICATIONS = "/api/platform/v1/merchant-applications";

    private Map<String, Object> row(String sql, Object... params) {
        return jdbc.sql(sql).params(params).query().singleRow();
    }

    private long count(String sql, Object... params) {
        return jdbc.sql(sql).params(params).query(Long.class).single();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 37})
    void approvingASingleStoreApplicationOpensTheMerchantWithStoreOwnerAndSettings(int second) throws Exception {
        ensureAdmin();
        String phone = randomPhone();
        long planId = createPlan(unique("单店基础版"), 1, 100);
        long applicationId = submitApplication(phone, "木棉法式甜品屋", "SINGLE");
        String expireAt = oneYearLater(second);

        JsonNode approved = data(asPlatform(jsonBody(post(APPLICATIONS + "/" + applicationId + "/approve"),
                "{\"planId\":\"%d\",\"planExpireAt\":\"%s\"}".formatted(planId, expireAt))));
        long merchantId = Long.parseLong(approved.get("merchantId").asString());
        String shopCode = approved.get("shopCode").asString();

        // 商户：唯一 shopCode、单店固定独立库存并锁定、占位子商户号、套餐与有效期
        assertThat(shopCode).matches("[a-z2-9]{8}");
        Map<String, Object> merchant = row("SELECT * FROM plat_merchant WHERE id = ?", merchantId);
        assertThat(merchant).containsEntry("shop_code", shopCode)
                .containsEntry("name", "木棉法式甜品屋")
                .containsEntry("business_mode", "SINGLE")
                .containsEntry("inventory_mode", "PER_STORE")
                .containsEntry("inventory_mode_locked", true)
                .containsEntry("status", "ACTIVE")
                .containsEntry("plan_id", planId)
                .containsEntry("wx_sub_mchid", "MOCK-" + shopCode)
                .containsEntry("application_id", applicationId);
        assertThat(merchant.get("plan_expire_at")).isEqualTo(OffsetDateTime.parse(expireAt).toLocalDateTime());

        // 商户配置：默认值
        assertThat(row("SELECT * FROM plat_merchant_setting WHERE merchant_id = ?", merchantId))
                .containsEntry("unpaid_cancel_minutes", 15).containsEntry("auto_confirm_days", 7)
                .containsEntry("points_earn_per_yuan", 1).containsEntry("points_per_yuan", 100)
                .containsEntry("points_max_deduct_ratio", 50).containsEntry("after_sale_days", 7)
                .containsEntry("pickup_overdue_days", 0).containsEntry("signed_auto_confirm_days", 3);

        // 默认门店 + 总分关系，都写在新商户名下
        Map<String, Object> store = row("SELECT * FROM store_location WHERE merchant_id = ?", merchantId);
        assertThat(store).containsEntry("type", "STORE").containsEntry("name", "木棉法式甜品屋")
                .containsEntry("is_hq_warehouse", false).containsEntry("status", "ACTIVE").containsEntry("phone", phone);
        assertThat(row("SELECT * FROM store_branch_relation WHERE merchant_id = ?", merchantId))
                .containsEntry("branch_id", store.get("id")).containsEntry("parent_id", 0L).containsEntry("path", "/0/")
                .containsEntry("relation_type", "DIRECT").containsEntry("status", "ACTIVE");

        // 老板账号：手机号账号 + 本商户的 OWNER
        Map<String, Object> account = row("SELECT * FROM auth_staff_account WHERE phone = ?", phone);
        assertThat(account).containsEntry("name", "许清禾").containsEntry("status", "ACTIVE").containsEntry("password_hash", null);
        assertThat(row("SELECT * FROM auth_merchant_staff WHERE merchant_id = ?", merchantId))
                .containsEntry("account_id", account.get("id")).containsEntry("role", "OWNER")
                .containsEntry("all_locations", true).containsEntry("status", "ACTIVE");

        // 申请：已通过，回填商户、审核人
        asPlatform(get(APPLICATIONS + "/" + applicationId))
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.merchantId").value(Long.toString(merchantId)))
                .andExpect(jsonPath("$.data.shopCode").value(shopCode))
                .andExpect(jsonPath("$.data.reviewedBy").value(Long.toString(ADMIN_ID)))
                .andExpect(jsonPath("$.data.reviewedByName").value("测试管理员"))
                .andExpect(jsonPath("$.data.reviewedAt").value(org.hamcrest.Matchers.endsWith("+08:00")));

        // 审计日志：平台操作，merchant_id 为 NULL
        Map<String, Object> log = row("SELECT * FROM sys_audit_log WHERE target_type = 'MERCHANT_APPLICATION' AND target_id = ?",
                applicationId);
        assertThat(log).containsEntry("merchant_id", null).containsEntry("actor_type", "PLATFORM")
                .containsEntry("actor_id", ADMIN_ID).containsEntry("action", "APPLICATION_APPROVE");
        JsonNode detail = json.readTree(log.get("detail").toString());
        assertThat(detail.get("merchantId").asString()).isEqualTo(Long.toString(merchantId));
        assertThat(detail.get("shopCode").asString()).isEqualTo(shopCode);

        // 新店铺立即可访问；申请人能查到进度和店铺入口
        mvc.perform(get("/api/mall/v1/" + shopCode + "/shop"))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.name").value("木棉法式甜品屋"));
        queryProgress(phone)
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.shopCode").value(shopCode))
                .andExpect(jsonPath("$.data.businessMode").value("SINGLE"))
                .andExpect(jsonPath("$.data.planName").value(org.hamcrest.Matchers.startsWith("单店基础版")))
                .andExpect(jsonPath("$.data.planExpireAt").value(expireAt))
                .andExpect(jsonPath("$.data.rejectedForm").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void chainApplicationGetsNoDefaultStoreAndAnUnlockedInventoryMode() throws Exception {
        long planId = createPlan(unique("连锁标准版"), 10, 500);

        JsonNode approved = openMerchant(randomPhone(), "青禾手作茶坊", "CHAIN", planId);
        long merchantId = Long.parseLong(approved.get("merchantId").asString());

        assertThat(row("SELECT * FROM plat_merchant WHERE id = ?", merchantId))
                .containsEntry("business_mode", "CHAIN").containsEntry("inventory_mode", "PER_STORE")
                .containsEntry("inventory_mode_locked", false);
        assertThat(count("SELECT COUNT(*) FROM store_location WHERE merchant_id = ?", merchantId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM auth_merchant_staff WHERE merchant_id = ? AND role = 'OWNER'", merchantId)).isEqualTo(1);
    }

    @Test
    void anOwnerPhoneThatAlreadyHasAnAccountIsReusedForTheSecondMerchant() throws Exception {
        long planId = createPlan(unique("复用版"), 1, 100);
        String phone = randomPhone();

        long first = Long.parseLong(openMerchant(phone, "一店", "SINGLE", planId).get("merchantId").asString());
        Thread.sleep(5100); // 同一手机号 5 秒内只处理一次提交
        long second = Long.parseLong(openMerchant(phone, "二店", "SINGLE", planId).get("merchantId").asString());

        assertThat(count("SELECT COUNT(*) FROM auth_staff_account WHERE phone = ?", phone)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT merchant_id FROM auth_merchant_staff s JOIN auth_staff_account a ON a.id = s.account_id "
                + "WHERE a.phone = ? ORDER BY s.id").param(phone).query(Long.class).list()).containsExactly(first, second);
    }

    @Test
    void rejectingRequiresAReasonAndTheApplicantCanSeeItThenResubmit() throws Exception {
        String phone = randomPhone();
        long applicationId = submitApplication(phone, "山谷精品咖啡", "CHAIN");

        asPlatform(jsonBody(post(APPLICATIONS + "/" + applicationId + "/reject"), "{\"reason\":\"  \"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("reason"))
                .andExpect(jsonPath("$.data.errors[0].message").value("请填写驳回原因"));
        asPlatform(jsonBody(post(APPLICATIONS + "/" + applicationId + "/reject"), "{\"reason\":\"营业执照照片模糊\"}"))
                .andExpect(jsonPath("$.code").value(0));

        // 通过短信验证码后：看到驳回原因，并带出上次填写的内容供修改（营业执照的对象 key 不外传）
        queryProgress(phone)
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.rejectReason").value("营业执照照片模糊"))
                .andExpect(jsonPath("$.data.shopName").value("山谷精品咖啡"))
                .andExpect(jsonPath("$.data.shopCode").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.rejectedForm.companyName").value("上海青禾餐饮管理有限公司"))
                .andExpect(jsonPath("$.data.rejectedForm.licenseNo").value("91310106MA1FY8821X"))
                .andExpect(jsonPath("$.data.rejectedForm.contactName").value("许清禾"))
                .andExpect(jsonPath("$.data.rejectedForm.contactPhone").value(phone))
                .andExpect(jsonPath("$.data.rejectedForm.shopName").value("山谷精品咖啡"))
                .andExpect(jsonPath("$.data.rejectedForm.businessMode").value("CHAIN"))
                .andExpect(jsonPath("$.data.rejectedForm.licenseFileKey").doesNotExist())
                .andExpect(jsonPath("$..licenseFileKey").isEmpty());

        // 驳回后不能再审核
        asPlatform(jsonBody(post(APPLICATIONS + "/" + applicationId + "/reject"), "{\"reason\":\"再驳一次\"}"))
                .andExpect(jsonPath("$.code").value(113002));

        // 重新提交：同一条记录改回待审核，驳回原因清空，历史留在审计日志
        Thread.sleep(5100); // 同一手机号 5 秒内只处理一次提交
        JsonNode resubmitted = data(mvc.perform(jsonBody(post("/api/mall/v1/merchant-applications"),
                applicationJson(phone, "山谷精品咖啡（新）", "CHAIN", licenseKey()))));
        assertThat(resubmitted.get("id").asString()).isEqualTo(Long.toString(applicationId));
        assertThat(resubmitted.get("resubmitted").asBoolean()).isTrue();
        assertThat(count("SELECT COUNT(*) FROM plat_merchant_application WHERE contact_phone = ?", phone)).isEqualTo(1);
        asPlatform(get(APPLICATIONS + "/" + applicationId))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.shopName").value("山谷精品咖啡（新）"))
                .andExpect(jsonPath("$.data.rejectReason").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.reviewedBy").value(org.hamcrest.Matchers.nullValue()));
        assertThat(jdbc.sql("SELECT action FROM sys_audit_log WHERE target_type = 'MERCHANT_APPLICATION' AND target_id = ? ORDER BY id")
                .param(applicationId).query(String.class).list()).containsExactly("APPLICATION_REJECT", "APPLICATION_RESUBMIT");
    }

    @Test
    void aPhoneWithAPendingApplicationCannotSubmitAnother() throws Exception {
        String phone = randomPhone();
        submitApplication(phone, "第一次", "SINGLE");
        Thread.sleep(5100);

        mvc.perform(jsonBody(post("/api/mall/v1/merchant-applications"), applicationJson(phone, "第二次", "SINGLE", licenseKey())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(112001));
        assertThat(count("SELECT COUNT(*) FROM plat_merchant_application WHERE contact_phone = ?", phone)).isEqualTo(1);
    }

    @Test
    void doubleClickOnSubmitCreatesOnlyOneApplication() throws Exception {
        String phone = randomPhone();
        submitApplication(phone, "连点", "SINGLE");

        mvc.perform(jsonBody(post("/api/mall/v1/merchant-applications"), applicationJson(phone, "连点", "SINGLE", licenseKey())))
                .andExpect(jsonPath("$.code").value(112007));
        assertThat(count("SELECT COUNT(*) FROM plat_merchant_application WHERE contact_phone = ?", phone)).isEqualTo(1);
    }

    @Test
    void submissionIsValidated() throws Exception {
        mvc.perform(jsonBody(post("/api/mall/v1/merchant-applications"), """
                        {"companyName":"","licenseNo":"123","contactName":"","contactPhone":"12345","shopName":"","businessMode":null}
                        """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[*].field").value(org.hamcrest.Matchers.containsInAnyOrder(
                        "companyName", "licenseNo", "contactName", "contactPhone", "shopName", "businessMode")));
        mvc.perform(jsonBody(post("/api/mall/v1/merchant-applications"),
                        applicationJson(randomPhone(), "店", "FRANCHISE", null)))
                .andExpect(jsonPath("$.code").value(100002));
    }

    @Test
    void licenseFileMustBeAKeyIssuedByTheUploadEndpoint() throws Exception {
        // 没传、或者指向桶里别的文件，都不接受
        for (String key : new String[] {null, "license/../other/secret.pdf", "public/abc.jpg", "license/202612/abc.exe",
            "license/" + "0".repeat(32) + "/20261215.exe", "license/" + "g".repeat(32) + "/20261215.pdf",
            "license/" + "0".repeat(32) + "/../../product/1.pdf"}) {
            mvc.perform(jsonBody(post("/api/mall/v1/merchant-applications"), applicationJson(randomPhone(), "店", "SINGLE", key)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(112008));
        }

        JsonNode upload = data(mvc.perform(jsonBody(post("/api/mall/v1/merchant-applications/license-upload-url"),
                "{\"contentType\":\"application/pdf\",\"size\":10485760}")));
        // key 以 128 位随机数开头：猜不到别人的文件，两次申请也不会重名
        assertThat(upload.get("key").asString()).matches("license/[0-9a-f]{32}/\\d{8}\\.pdf");
        assertThat(licenseKey()).isNotEqualTo(licenseKey());
        assertThat(upload.get("url").asString()).startsWith("https://s3.test.invalid/test-private/license/")
                .contains("X-Amz-Signature=").doesNotContain("test-secret-key")
                // 文件类型和大小都签进去了：换类型、换大小上传会被对象存储拒绝
                .contains("content-length").contains("content-type");
        assertThat(upload.get("contentType").asString()).isEqualTo("application/pdf");
        assertThat(upload.get("contentLength").asLong()).isEqualTo(10485760L);
        assertThat(upload.get("contentLength").isNumber()).isTrue();
        assertThat(upload.get("expiresInSeconds").asInt()).isEqualTo(600);

        // 大小上限 10MB，超过、为 0、没传都不给签名
        for (String size : new String[] {"10485761", "0", "-1", "null"}) {
            mvc.perform(jsonBody(post("/api/mall/v1/merchant-applications/license-upload-url"),
                            "{\"contentType\":\"application/pdf\",\"size\":" + size + "}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(100001))
                    .andExpect(jsonPath("$.data.errors[0].field").value("size"));
        }
        mvc.perform(jsonBody(post("/api/mall/v1/merchant-applications/license-upload-url"),
                        "{\"contentType\":\"application/pdf\",\"size\":10485761}"))
                .andExpect(jsonPath("$.data.errors[0].message").value("文件不能超过 10MB"));

        mvc.perform(jsonBody(post("/api/mall/v1/merchant-applications/license-upload-url"), "{\"contentType\":\"text/html\",\"size\":100}"))
                .andExpect(jsonPath("$.code").value(112009));
    }

    @Test
    void platformDetailReturnsATemporaryLicenseUrlAndListCanBeFiltered() throws Exception {
        String phone = randomPhone();
        String shopName = unique("筛选店");
        long applicationId = submitApplication(phone, shopName, "CHAIN");

        asPlatform(get(APPLICATIONS + "/" + applicationId))
                .andExpect(jsonPath("$.data.contactPhone").value(phone))
                .andExpect(jsonPath("$.data.licenseNo").value("91310106MA1FY8821X"))
                .andExpect(jsonPath("$.data.licenseFileUrl").value(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.startsWith("https://s3.test.invalid/test-private/license/"),
                        org.hamcrest.Matchers.containsString("X-Amz-Expires=900"))));

        asPlatform(get(APPLICATIONS).param("status", "PENDING").param("businessMode", "CHAIN").param("keyword", shopName))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(applicationId)))
                .andExpect(jsonPath("$.data.list[0].status").value("PENDING"));
        asPlatform(get(APPLICATIONS).param("keyword", phone)).andExpect(jsonPath("$.data.total").value(1));
        asPlatform(get(APPLICATIONS).param("status", "APPROVED").param("keyword", shopName))
                .andExpect(jsonPath("$.data.total").value(0)).andExpect(jsonPath("$.data.list").isEmpty());
        asPlatform(get(APPLICATIONS).param("sort", "companyName,asc")).andExpect(jsonPath("$.code").value(100005));
        asPlatform(get(APPLICATIONS + "/987654321")).andExpect(jsonPath("$.code").value(113005));
    }

    @Test
    void approvalChecksPlanAndExpiry() throws Exception {
        long applicationId = submitApplication(randomPhone(), "校验店", "SINGLE");
        long planId = createPlan(unique("停用版"), 1, 10);
        String approve = APPLICATIONS + "/" + applicationId + "/approve";

        asPlatform(jsonBody(post(approve), "{\"planId\":\"%d\",\"planExpireAt\":\"2020-01-01T00:00:00+08:00\"}".formatted(planId)))
                .andExpect(jsonPath("$.code").value(112003));
        asPlatform(jsonBody(post(approve), "{\"planId\":\"987654321\",\"planExpireAt\":\"%s\"}".formatted(oneYearLater())))
                .andExpect(jsonPath("$.code").value(113004));
        asPlatform(jsonBody(post(approve), "{}"))
                .andExpect(jsonPath("$.code").value(100001));
        asPlatform(jsonBody(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .patch("/api/platform/v1/plans/" + planId + "/status"), "{\"status\":\"DISABLED\"}"));
        asPlatform(jsonBody(post(approve), "{\"planId\":\"%d\",\"planExpireAt\":\"%s\"}".formatted(planId, oneYearLater())))
                .andExpect(jsonPath("$.code").value(112002));

        // 都没通过：申请仍是待审核，没有建出商户
        assertThat(row("SELECT status, merchant_id FROM plat_merchant_application WHERE id = ?", applicationId))
                .containsEntry("status", "PENDING").containsEntry("merchant_id", null);
        assertThat(count("SELECT COUNT(*) FROM plat_merchant WHERE application_id = ?", applicationId)).isZero();
    }

    @Test
    void concurrentApprovalsOpenExactlyOneMerchant() throws Exception {
        long planId = createPlan(unique("并发版"), 1, 10);
        String phone = randomPhone();
        long applicationId = submitApplication(phone, "并发店", "SINGLE");
        String token = platformToken();
        String body = "{\"planId\":\"%d\",\"planExpireAt\":\"%s\"}".formatted(planId, oneYearLater());
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<Integer> task = () -> {
                    start.await(10, TimeUnit.SECONDS);
                    String response = mvc.perform(jsonBody(post(APPLICATIONS + "/" + applicationId + "/approve"), body)
                            .header("Authorization", token)).andReturn().getResponse().getContentAsString();
                    return json.readTree(response).get("code").asInt();
                };
                futures.add(pool.submit(task));
            }
            start.countDown();
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> future : futures) {
                codes.add(future.get(30, TimeUnit.SECONDS));
            }

            assertThat(codes).containsOnly(0, 113002);
            assertThat(codes.stream().filter(code -> code == 0)).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("SELECT COUNT(*) FROM plat_merchant WHERE application_id = ?", applicationId)).isEqualTo(1);
        long merchantId = jdbc.sql("SELECT id FROM plat_merchant WHERE application_id = ?").param(applicationId).query(Long.class).single();
        assertThat(count("SELECT COUNT(*) FROM store_location WHERE merchant_id = ?", merchantId)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM auth_merchant_staff WHERE merchant_id = ?", merchantId)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM sys_audit_log WHERE target_type = 'MERCHANT_APPLICATION' AND target_id = ?",
                applicationId)).isEqualTo(1);
    }

    @Test
    void progressIsOnlyShownAfterTheSmsCodeIsVerified() throws Exception {
        String phone = randomPhone();
        submitApplication(phone, "要验证的店", "SINGLE");

        // 只有手机号、没有验证码：参数校验就过不去，什么资料都拿不到
        mvc.perform(jsonBody(post(PROGRESS), "{\"contactPhone\":\"" + phone + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("code"))
                .andExpect(jsonPath("$.data.status").doesNotExist());
        // 没获取过验证码就瞎填
        mvc.perform(jsonBody(post(PROGRESS), "{\"contactPhone\":\"%s\",\"code\":\"123456\"}".formatted(phone)))
                .andExpect(jsonPath("$.code").value(122004)).andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));

        String code = requestProgressCode(phone);
        assertThat(code).matches("\\d{6}");
        assertThat(sms.to(phone).getLast().templateCode()).isEqualTo("VERIFY_CODE");
        // 输错：拒绝，且不返回任何申请信息
        String wrong = code.equals("000000") ? "000001" : "000000";
        mvc.perform(jsonBody(post(PROGRESS), "{\"contactPhone\":\"%s\",\"code\":\"%s\"}".formatted(phone, wrong)))
                .andExpect(jsonPath("$.code").value(122004)).andExpect(jsonPath("$.msg").value("验证码错误或已过期"))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
        // 别人手机号的验证码不能用来查这个手机号
        String otherPhone = randomPhone();
        String otherCode = requestProgressCode(otherPhone);
        if (!otherCode.equals(code)) {
            mvc.perform(jsonBody(post(PROGRESS), "{\"contactPhone\":\"%s\",\"code\":\"%s\"}".formatted(phone, otherCode)))
                    .andExpect(jsonPath("$.code").value(122004));
        }

        // 正确的验证码：返回进度；验证码只能用一次
        String body = "{\"contactPhone\":\"%s\",\"code\":\"%s\"}".formatted(phone, code);
        mvc.perform(jsonBody(post(PROGRESS), body))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.shopName").value("要验证的店"))
                // 待审核的申请不带出表单
                .andExpect(jsonPath("$.data.rejectedForm").value(org.hamcrest.Matchers.nullValue()));
        mvc.perform(jsonBody(post(PROGRESS), body)).andExpect(jsonPath("$.code").value(122004));
    }

    @Test
    void customerLoginCodeCannotBeUsedToReadAnApplication() throws Exception {
        String phone = randomPhone();
        long applicationId = submitApplication(phone, "串场景的店", "SINGLE");
        asPlatform(jsonBody(post(APPLICATIONS + "/" + applicationId + "/reject"), "{\"reason\":\"资料不全\"}"));

        // 同一个手机号在某个店铺的登录页拿到的登录验证码
        mvc.perform(jsonBody(post("/api/mall/v1/" + shopCode(7203L) + "/auth/sms-code"),
                        "{\"phone\":\"%s\",\"scene\":\"LOGIN\"}".formatted(phone)).with(request -> {
                            request.setRemoteAddr("10.8.0.1");
                            return request;
                        }))
                .andExpect(jsonPath("$.code").value(0));
        String loginCode = sms.lastCode(phone);

        mvc.perform(jsonBody(post(PROGRESS), "{\"contactPhone\":\"%s\",\"code\":\"%s\"}".formatted(phone, loginCode)))
                .andExpect(jsonPath("$.code").value(122004)).andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
        // 反过来：顾客登录接口不发入驻申请场景的验证码
        mvc.perform(jsonBody(post("/api/mall/v1/" + shopCode(7203L) + "/auth/sms-code"),
                        "{\"phone\":\"%s\",\"scene\":\"MERCHANT_APPLICATION\"}".formatted(randomPhone())))
                .andExpect(jsonPath("$.code").value(100002));
    }

    @Test
    void progressSmsCodeIsRateLimitedPerPhone() throws Exception {
        String phone = randomPhone();
        requestProgressCode(phone);

        // 60 秒内再要一次：被拒绝，并告知还要等多久；不会多发一条短信
        mvc.perform(jsonBody(post(SMS_CODE), "{\"contactPhone\":\"" + phone + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(122001))
                .andExpect(jsonPath("$.data.retryAfterSeconds").value(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.greaterThan(0), org.hamcrest.Matchers.lessThanOrEqualTo(60))));
        assertThat(sms.to(phone)).hasSize(1);
        mvc.perform(jsonBody(post(SMS_CODE), "{\"contactPhone\":\"12345\"}")).andExpect(jsonPath("$.code").value(100001));
    }

    @Test
    void statusQueryForAnUnknownPhoneSaysNotFoundAndReviewApisNeedAPlatformToken() throws Exception {
        // 没申请过的手机号也能收到验证码（不泄露"谁申请过"），验证通过后才告知没有申请
        queryProgress(randomPhone()).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(113005));
        mvc.perform(jsonBody(post(PROGRESS), "{\"contactPhone\":\"abc\",\"code\":\"123456\"}"))
                .andExpect(jsonPath("$.code").value(100001));

        long applicationId = submitApplication(randomPhone(), "鉴权店", "SINGLE");
        mvc.perform(get(APPLICATIONS)).andExpect(status().isUnauthorized());
        mvc.perform(jsonBody(post(APPLICATIONS + "/" + applicationId + "/approve"), "{}")
                .header("Authorization", merchantToken(7201L))).andExpect(status().isUnauthorized());
        assertThat(row("SELECT status FROM plat_merchant_application WHERE id = ?", applicationId)).containsEntry("status", "PENDING");
    }
}
