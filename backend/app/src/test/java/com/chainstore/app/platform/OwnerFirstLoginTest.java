package com.chainstore.app.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tools.jackson.databind.JsonNode;

/** 入驻审核通过时创建的老板账号（没有密码）：验证码登录 → 设置密码 → 之后可以密码登录（F1 → F2 串起来）。 */
@Timeout(60)
class OwnerFirstLoginTest extends PlatformTestSupport {

    @Test
    void ownerCreatedOnApprovalLogsInBySmsSetsPasswordThenUsesIt() throws Exception {
        String phone = randomPhone();
        long planId = createPlan(unique("老板登录版"), 3, 100);
        JsonNode opened = openMerchant(phone, "橘子烘焙", "SINGLE", planId);
        String merchantId = opened.get("merchantId").asString();

        // 没有密码，密码登录不行
        mvc.perform(jsonBody(post("/api/merchant/v1/auth/login"), "{\"phone\":\"%s\",\"password\":\"Abcd1234\"}".formatted(phone)))
                .andExpect(jsonPath("$.code").value(121002));

        data(mvc.perform(jsonBody(post("/api/merchant/v1/auth/sms-code"), "{\"phone\":\"%s\"}".formatted(phone)).with(request -> {
            request.setRemoteAddr("10.30.0.1");
            return request;
        })));
        assertThat(sms.to(phone).getLast().templateCode()).isEqualTo("LOGIN_CODE");
        JsonNode login = data(mvc.perform(jsonBody(post("/api/merchant/v1/auth/login-by-sms"),
                "{\"phone\":\"%s\",\"code\":\"%s\"}".formatted(phone, sms.lastCode(phone)))));
        assertThat(login.get("passwordSet").asBoolean()).isFalse();
        JsonNode session = login.get("session");
        assertThat(session.get("merchantId").asString()).isEqualTo(merchantId);
        assertThat(session.get("role").asString()).isEqualTo("OWNER");
        String token = "Bearer " + session.get("token").asString();

        JsonNode context = data(mvc.perform(get("/api/merchant/v1/me/context").header("Authorization", token)));
        assertThat(context.get("merchant").get("name").asString()).isEqualTo("橘子烘焙");
        assertThat(context.get("merchant").get("businessMode").asString()).isEqualTo("SINGLE");
        assertThat(context.get("staff").get("name").asString()).isEqualTo("许清禾");
        // 单店商户的默认门店
        assertThat(context.get("stores")).hasSize(1);
        assertThat(context.get("stores").get(0).get("code").asString()).isEqualTo("S001");

        JsonNode afterSet = data(mvc.perform(jsonBody(put("/api/merchant/v1/me/password"), "{\"newPassword\":\"Abcd1234\"}")
                .header("Authorization", token)));
        assertThat(afterSet.get("passwordSet").asBoolean()).isTrue();
        JsonNode passwordLogin = data(mvc.perform(jsonBody(post("/api/merchant/v1/auth/login"),
                "{\"phone\":\"%s\",\"password\":\"Abcd1234\"}".formatted(phone))));
        assertThat(passwordLogin.get("session").get("merchantId").asString()).isEqualTo(merchantId);
    }
}
