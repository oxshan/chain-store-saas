package com.chainstore.app.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tools.jackson.databind.JsonNode;

/** 商户后台登录：密码 / 验证码、首次设置密码、多商户选择与切换、刷新与退出。 */
@Timeout(60)
class StaffLoginTest extends StaffTestSupport {

    private static final String CONTEXT = "/api/merchant/v1/me/context";

    @Test
    void passwordLoginIntoTheOnlyMerchantReturnsSessionDirectly() throws Exception {
        long m = newMerchant();
        String phone = randomPhone();
        long staffId = staff(m, account(phone, "林晓夏", PASSWORD), "OWNER");

        JsonNode result = data(passwordLogin(phone, PASSWORD));
        assertThat(result.get("ticket").isNull()).isTrue();
        assertThat(result.get("passwordSet").asBoolean()).isTrue();
        assertThat(result.get("merchants")).hasSize(1);
        JsonNode session = result.get("session");
        assertThat(session.get("merchantId").asString()).isEqualTo(id(m));
        assertThat(session.get("role").asString()).isEqualTo("OWNER");
        assertThat(session.get("expiresAt").asString()).contains("+08:00");

        JsonNode context = data(mvc.perform(auth(get(CONTEXT), bearer(session))));
        assertThat(context.get("merchant").get("id").asString()).isEqualTo(id(m));
        assertThat(context.get("staff").get("id").asString()).isEqualTo(id(staffId));
        assertThat(context.get("staff").get("name").asString()).isEqualTo("林晓夏");
        assertThat(context.get("staff").get("phone").asString()).isEqualTo(phone.substring(0, 3) + "****" + phone.substring(7));
        assertThat(context.get("allLocations").asBoolean()).isTrue();
        assertThat(context.get("passwordSet").asBoolean()).isTrue();
    }

    @Test
    void wrongPasswordUnknownPhoneAndNoPasswordAllLookTheSameAndFiveFailuresLock() throws Exception {
        long m = newMerchant();
        String withPassword = randomPhone();
        String withoutPassword = randomPhone();
        staff(m, account(withPassword, "有密码", PASSWORD), "ADMIN");
        staff(m, account(withoutPassword, "没密码", null), "ADMIN");

        passwordLogin(withPassword, "wrong-pass-1").andExpect(jsonPath("$.code").value(121002));
        passwordLogin(randomPhone(), PASSWORD).andExpect(jsonPath("$.code").value(121002));
        passwordLogin(withoutPassword, PASSWORD).andExpect(jsonPath("$.code").value(121002))
                .andExpect(jsonPath("$.msg").value("手机号或密码错误；首次登录请使用验证码登录"));

        for (int i = 2; i <= 5; i++) {
            passwordLogin(withPassword, "wrong-pass-" + i).andExpect(jsonPath("$.code").value(121002));
        }
        // 锁定后即使密码正确也不能登录
        passwordLogin(withPassword, PASSWORD).andExpect(jsonPath("$.code").value(121003))
                .andExpect(jsonPath("$.msg").value("登录失败次数过多，请 15 分钟后再试"));
    }

    @Test
    void accountWithoutPasswordLogsInBySmsThenSetsPasswordAndOtherSessionsAreRevoked() throws Exception {
        long m = newMerchant();
        String phone = randomPhone();
        staff(m, account(phone, "老板", null), "OWNER");

        JsonNode first = data(smsLogin(phone, requestCode(phone)));
        assertThat(first.get("passwordSet").asBoolean()).isFalse();
        String smsToken = bearer(first.get("session"));
        assertThat(data(mvc.perform(auth(get(CONTEXT), smsToken))).get("passwordSet").asBoolean()).isFalse();
        // 第二个会话（另一台设备）
        String otherDevice = bearer(data(smsLogin(phone, requestCode(phone))).get("session"));

        // 密码强度
        mvc.perform(auth(json(put("/api/merchant/v1/me/password"), "{\"newPassword\":\"12345678\"}"), smsToken))
                .andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("newPassword"));

        // 首次设置不需要原密码
        JsonNode session = data(mvc.perform(auth(json(put("/api/merchant/v1/me/password"),
                "{\"newPassword\":\"%s\"}".formatted(PASSWORD)), smsToken)));
        assertThat(session.get("passwordSet").asBoolean()).isTrue();
        String newToken = bearer(session);

        mvc.perform(auth(get(CONTEXT), newToken)).andExpect(status().isOk()).andExpect(jsonPath("$.data.passwordSet").value(true));
        mvc.perform(auth(get(CONTEXT), smsToken)).andExpect(status().isUnauthorized());
        mvc.perform(auth(get(CONTEXT), otherDevice)).andExpect(status().isUnauthorized());
        assertThat(data(passwordLogin(phone, PASSWORD)).get("session").isNull()).isFalse();
        assertThat(jdbc.sql("SELECT password_hash FROM auth_staff_account WHERE phone = ?").param(phone).query(String.class).single())
                .startsWith("$2").doesNotContain(PASSWORD);
    }

    @Test
    void changingAnExistingPasswordRequiresTheOldOne() throws Exception {
        long m = newMerchant();
        String phone = randomPhone();
        staff(m, account(phone, "管理员", PASSWORD), "ADMIN");
        String token = bearer(data(passwordLogin(phone, PASSWORD)).get("session"));

        mvc.perform(auth(json(put("/api/merchant/v1/me/password"), "{\"newPassword\":\"NewPass2026\"}"), token))
                .andExpect(jsonPath("$.code").value(122012));
        mvc.perform(auth(json(put("/api/merchant/v1/me/password"), "{\"oldPassword\":\"nope12345\",\"newPassword\":\"NewPass2026\"}"), token))
                .andExpect(jsonPath("$.code").value(121007));
        data(mvc.perform(auth(json(put("/api/merchant/v1/me/password"),
                "{\"oldPassword\":\"%s\",\"newPassword\":\"NewPass2026\"}".formatted(PASSWORD)), token)));

        passwordLogin(phone, PASSWORD).andExpect(jsonPath("$.code").value(121002));
        data(passwordLogin(phone, "NewPass2026"));
    }

    @Test
    void smsCodesAreScopedToStaffLoginAndUnknownPhonesGetNoSms() throws Exception {
        long m = newMerchant();
        String phone = randomPhone();
        staff(m, account(phone, "店员", null), "CLERK", newStore(m, "静安店"));

        // 不是员工的手机号：接口照常返回，但不发短信
        String stranger = randomPhone();
        assertThat(requestCode(stranger)).isNull();
        assertThat(sms.to(stranger)).isEmpty();

        String code = requestCode(phone);
        assertThat(code).matches("\\d{6}");
        assertThat(jdbc.sql("SELECT scene FROM sys_sms_log WHERE phone = ? ORDER BY created_at DESC LIMIT 1").param(phone)
                .query(String.class).single()).isEqualTo("STAFF_LOGIN");
        // 员工登录的验证码不能用于顾客登录
        mvc.perform(json(post("/api/mall/v1/" + shopCode(m) + "/auth/login-by-sms"),
                "{\"phone\":\"%s\",\"code\":\"%s\"}".formatted(phone, code))).andExpect(jsonPath("$.code").value(122004));
        // 顾客登录接口也不能发员工场景的验证码
        mvc.perform(json(post("/api/mall/v1/" + shopCode(m) + "/auth/sms-code"),
                "{\"phone\":\"%s\",\"scene\":\"STAFF_LOGIN\"}".formatted(phone))).andExpect(jsonPath("$.code").value(100002));

        smsLogin(phone, "000000".equals(code) ? "111111" : "000000").andExpect(jsonPath("$.code").value(122004));
        JsonNode result = data(smsLogin(phone, code));
        assertThat(result.get("session").get("role").asString()).isEqualTo("CLERK");
        // 验证码用过即作废
        smsLogin(phone, code).andExpect(jsonPath("$.code").value(122004));
    }

    @Test
    void accountInTwoMerchantsSelectsAndSwitchesBetweenThem() throws Exception {
        long a = newMerchant();
        long b = newMerchant();
        String phone = randomPhone();
        long accountId = account(phone, "两家店的老板", PASSWORD);
        staff(a, accountId, "OWNER");
        long staffInB = staff(b, accountId, "STORE_MANAGER", newStore(b, "B 一店"));

        JsonNode result = data(passwordLogin(phone, PASSWORD));
        assertThat(result.get("session").isNull()).isTrue();
        assertThat(result.get("merchants")).hasSize(2);
        List<String> ids = new ArrayList<>();
        result.get("merchants").forEach(o -> ids.add(o.get("merchantId").asString()));
        assertThat(ids).containsExactly(id(a), id(b));
        String ticket = result.get("ticket").asString();

        // 不属于的商户不能选
        mvc.perform(json(post("/api/merchant/v1/auth/select-merchant"), "{\"ticket\":\"%s\",\"merchantId\":\"%d\"}".formatted(ticket, newMerchant())))
                .andExpect(jsonPath("$.code").value(121006));
        JsonNode inB = data(mvc.perform(json(post("/api/merchant/v1/auth/select-merchant"),
                "{\"ticket\":\"%s\",\"merchantId\":\"%d\"}".formatted(ticket, b))));
        assertThat(inB.get("role").asString()).isEqualTo("STORE_MANAGER");
        String tokenB = bearer(inB);
        JsonNode contextB = data(mvc.perform(auth(get(CONTEXT), tokenB)));
        assertThat(contextB.get("merchant").get("id").asString()).isEqualTo(id(b));
        assertThat(contextB.get("staff").get("id").asString()).isEqualTo(id(staffInB));
        // 凭证只能用一次
        mvc.perform(json(post("/api/merchant/v1/auth/select-merchant"), "{\"ticket\":\"%s\",\"merchantId\":\"%d\"}".formatted(ticket, a)))
                .andExpect(jsonPath("$.code").value(121005));
        mvc.perform(json(post("/api/merchant/v1/auth/select-merchant"), "{\"ticket\":\"forged\",\"merchantId\":\"%d\"}".formatted(a)))
                .andExpect(jsonPath("$.code").value(121005));

        assertThat(data(mvc.perform(auth(get("/api/merchant/v1/auth/merchants"), tokenB)))).hasSize(2);
        JsonNode inA = data(mvc.perform(auth(json(post("/api/merchant/v1/auth/switch-merchant"), "{\"merchantId\":\"%d\"}".formatted(a)), tokenB)));
        String tokenA = bearer(inA);
        assertThat(data(mvc.perform(auth(get(CONTEXT), tokenA))).get("merchant").get("id").asString()).isEqualTo(id(a));
        // 切换后旧 token 作废
        mvc.perform(auth(get(CONTEXT), tokenB)).andExpect(status().isUnauthorized());
    }

    @Test
    void suspendedMerchantsAndDisabledMembershipsCannotBeEnteredButExpiredPlansCan() throws Exception {
        long active = newMerchant();
        long suspended = newMerchant();
        long expired = newMerchant();
        long disabledIn = newMerchant();
        jdbc.sql("UPDATE plat_merchant SET status = 'SUSPENDED' WHERE id = ?").param(suspended).update();
        jdbc.sql("UPDATE plat_merchant SET plan_expire_at = '2020-01-01 00:00:00' WHERE id = ?").param(expired).update();
        String phone = randomPhone();
        long accountId = account(phone, "多店员工", PASSWORD);
        staff(active, accountId, "ADMIN");
        staff(suspended, accountId, "ADMIN");
        staff(expired, accountId, "ADMIN");
        long disabledStaff = staff(disabledIn, accountId, "ADMIN");
        jdbc.sql("UPDATE auth_merchant_staff SET status = 'DISABLED' WHERE id = ?").param(disabledStaff).update();

        JsonNode result = data(passwordLogin(phone, PASSWORD));
        JsonNode merchants = result.get("merchants");
        assertThat(merchants).hasSize(4);
        assertThat(option(merchants, suspended).get("selectable").asBoolean()).isFalse();
        assertThat(option(merchants, suspended).get("reason").asString()).isEqualTo("商户已被平台停用");
        assertThat(option(merchants, disabledIn).get("reason").asString()).isEqualTo("你在该商户的账号已停用");
        assertThat(option(merchants, expired).get("selectable").asBoolean()).isTrue();
        assertThat(option(merchants, expired).get("planExpired").asBoolean()).isTrue();
        assertThat(option(merchants, active).get("planExpired").asBoolean()).isFalse();

        String ticket = result.get("ticket").asString();
        mvc.perform(json(post("/api/merchant/v1/auth/select-merchant"), "{\"ticket\":\"%s\",\"merchantId\":\"%d\"}".formatted(ticket, suspended)))
                .andExpect(jsonPath("$.code").value(121006)).andExpect(jsonPath("$.msg").value("无法进入该商户：商户已被平台停用"));
        mvc.perform(json(post("/api/merchant/v1/auth/select-merchant"), "{\"ticket\":\"%s\",\"merchantId\":\"%d\"}".formatted(ticket, disabledIn)))
                .andExpect(jsonPath("$.code").value(121006));
        String token = bearer(data(mvc.perform(json(post("/api/merchant/v1/auth/select-merchant"),
                "{\"ticket\":\"%s\",\"merchantId\":\"%d\"}".formatted(ticket, expired)))));
        mvc.perform(auth(get(CONTEXT), token)).andExpect(jsonPath("$.data.merchant.planExpired").value(true));
    }

    @Test
    void logoutAndRefreshRevokeTheOldToken() throws Exception {
        long m = newMerchant();
        String token = loginAs(m, "ADMIN");

        String refreshed = bearer(data(mvc.perform(auth(post("/api/merchant/v1/auth/refresh"), token))));
        mvc.perform(auth(get(CONTEXT), token)).andExpect(status().isUnauthorized());
        mvc.perform(auth(get(CONTEXT), refreshed)).andExpect(status().isOk());

        data(mvc.perform(auth(post("/api/merchant/v1/auth/logout"), refreshed)));
        mvc.perform(auth(get(CONTEXT), refreshed)).andExpect(status().isUnauthorized());
        // 未登录访问
        mvc.perform(get(CONTEXT)).andExpect(status().isUnauthorized());
    }

    @Test
    void disabledAccountCannotLogIn() throws Exception {
        long m = newMerchant();
        String phone = randomPhone();
        long accountId = account(phone, "停用账号", PASSWORD);
        staff(m, accountId, "ADMIN");
        String token = bearer(data(passwordLogin(phone, PASSWORD)).get("session"));
        jdbc.sql("UPDATE auth_staff_account SET status = 'DISABLED' WHERE id = ?").param(accountId).update();

        passwordLogin(phone, PASSWORD).andExpect(jsonPath("$.code").value(121004));
        mvc.perform(auth(get(CONTEXT), token)).andExpect(status().isUnauthorized());
    }

    private static JsonNode option(JsonNode merchants, long merchantId) {
        for (JsonNode option : merchants) {
            if (option.get("merchantId").asString().equals(Long.toString(merchantId))) {
                return option;
            }
        }
        throw new AssertionError("没有商户 " + merchantId);
    }
}
