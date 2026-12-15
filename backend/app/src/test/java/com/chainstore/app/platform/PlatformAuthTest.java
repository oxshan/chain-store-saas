package com.chainstore.app.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

/** 平台管理员登录。 */
class PlatformAuthTest extends PlatformTestSupport {

    @Autowired
    PasswordEncoder encoder;

    private String createAdmin(String status) {
        String username = unique("ops_");
        jdbc.sql("""
                INSERT INTO plat_admin (id, username, password_hash, name, status, created_at, updated_at)
                VALUES (?, ?, ?, '运营小王', ?, NOW(3), NOW(3))
                """).params(System.nanoTime(), username, encoder.encode("correct-horse-1"), status).update();
        return username;
    }

    private ResultActions login(String username, String password) throws Exception {
        return mvc.perform(jsonBody(post("/api/platform/v1/auth/login"),
                "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password)));
    }

    @Test
    void loginIssuesAPlatformTokenThatWorksOnPlatformApisOnly() throws Exception {
        String username = createAdmin("ACTIVE");

        JsonNode result = data(login(username, "correct-horse-1"));

        assertThat(result.get("admin").get("username").asString()).isEqualTo(username);
        assertThat(result.get("admin").get("name").asString()).isEqualTo("运营小王");
        assertThat(result.get("expiresAt").asString()).endsWith("+08:00");
        assertThat(result.has("passwordHash")).isFalse();
        String bearer = "Bearer " + result.get("token").asString();
        mvc.perform(get("/api/platform/v1/plans").header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        // 平台 token 不能用在商户后台
        mvc.perform(get("/api/merchant/v1/settings").header("Authorization", bearer)).andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPasswordUnknownAccountAndDisabledAccountAllLookTheSame() throws Exception {
        String active = createAdmin("ACTIVE");
        String disabled = createAdmin("DISABLED");

        for (ResultActions attempt : new ResultActions[] {
            login(active, "wrong-password"), login(unique("nobody_"), "correct-horse-1"), login(disabled, "correct-horse-1")}) {
            attempt.andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(111002))
                    .andExpect(jsonPath("$.msg").value("账号或密码错误"))
                    .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
        }
    }

    @Test
    void accountIsLockedAfterFiveFailuresEvenForTheCorrectPassword() throws Exception {
        String username = createAdmin("ACTIVE");
        for (int i = 0; i < 5; i++) {
            login(username, "wrong-" + i).andExpect(jsonPath("$.code").value(111002));
        }

        login(username, "correct-horse-1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(111003))
                .andExpect(jsonPath("$.msg").value("登录失败次数过多，请 15 分钟后再试"));
        // 大小写不同也算同一个账号，不能绕过锁定
        login(username.toUpperCase(), "correct-horse-1").andExpect(jsonPath("$.code").value(111003));
    }

    @Test
    void successfulLoginResetsTheFailureCounter() throws Exception {
        String username = createAdmin("ACTIVE");
        for (int i = 0; i < 4; i++) {
            login(username, "wrong-" + i).andExpect(jsonPath("$.code").value(111002));
        }
        data(login(username, "correct-horse-1"));
        for (int i = 0; i < 4; i++) {
            login(username, "wrong-" + i).andExpect(jsonPath("$.code").value(111002));
        }

        data(login(username, "correct-horse-1"));
    }

    @Test
    void blankFieldsFailValidation() throws Exception {
        login("", "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[*].field").value(org.hamcrest.Matchers.containsInAnyOrder("username", "password")));
    }

    @Test
    void otherPlatformApisStillRequireAToken() throws Exception {
        mvc.perform(get("/api/platform/v1/plans")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(101001));
        mvc.perform(get("/api/platform/v1/merchants").header("Authorization", merchantToken(7101L)))
                .andExpect(status().isUnauthorized());
    }
}
