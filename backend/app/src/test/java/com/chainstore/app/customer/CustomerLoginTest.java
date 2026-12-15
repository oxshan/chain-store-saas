package com.chainstore.app.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;

/**
 * 短信验证码 + 顾客登录（issue #2 的验收标准）：
 * 验证码规则与频控错误码、Redis 不存明文、sys_sms_log 脱敏、同一手机号跨商户是同一个顾客、登录事件按商户发出。
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CustomerLoginTest extends CustomerTestSupport {

    private static final long MERCHANT_A = 7101L;
    private static final long MERCHANT_B = 7102L;
    private static final long MERCHANT_SUSPENDED = 7103L;

    private String shopA;
    private String shopB;
    private String suspendedShop;

    @BeforeAll
    void createShops() {
        shopA = createShop(MERCHANT_A, "ACTIVE");
        shopB = createShop(MERCHANT_B, "ACTIVE");
        suspendedShop = createShop(MERCHANT_SUSPENDED, "SUSPENDED");
    }

    private Map<String, Object> customerRow(String phone) {
        return jdbc.sql("SELECT * FROM auth_customer WHERE phone = ?").param(phone).query().singleRow();
    }

    private List<Map<String, Object>> loginEvents(long customerId) {
        return jdbc.sql("SELECT merchant_id, topic, status, payload->>'$.customerId' AS customer_id, "
                        + "payload->>'$.merchantId' AS payload_merchant_id FROM sys_mq_outbox "
                        + "WHERE topic = 'customer-logged-in-shop' AND payload->>'$.customerId' = ? ORDER BY id")
                .param(Long.toString(customerId)).query().listOfRows();
    }

    // ---------- 验证码：内容、存储、日志 ----------

    @Test
    void smsCodeIsSixDigitsSentThroughTheSenderAndNeverStoredInPlaintext() throws Exception {
        String phone = newPhone();

        mvc.perform(sendCodeRequest(shopA, phone, newIp()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.retryAfterSeconds").value(60));

        assertThat(sms.to(phone)).singleElement().satisfies(message -> {
            assertThat(message.templateCode()).isEqualTo("LOGIN_CODE");
            assertThat(message.params().get("code")).matches("\\d{6}");
            assertThat(message.params().get("minutes")).isEqualTo("5");
        });
        String code = sms.lastCode(phone);

        // Redis 里只有哈希：验证码的任何一个字段都不等于、也不包含明文
        Map<Object, Object> stored = redis.opsForHash().entries("sms:code:LOGIN:" + phone);
        assertThat(stored).containsOnlyKeys("hash", "expireAt");
        assertThat(stored.get("hash").toString()).matches("[0-9a-f]{64}").doesNotContain(code);
        assertThat(redis.getExpire("sms:code:LOGIN:" + phone, TimeUnit.SECONDS)).isBetween(300L, 360L);

        // 发送日志：内容脱敏，验证码不落库
        Map<String, Object> log = jdbc.sql("SELECT * FROM sys_sms_log WHERE phone = ?").param(phone).query().singleRow();
        assertThat(log.get("scene")).isEqualTo("LOGIN");
        assertThat(log.get("provider")).isEqualTo("MOCK");
        assertThat(log.get("status")).isEqualTo("SENT");
        assertThat(log.get("content_masked")).isEqualTo("您的登录验证码是 ******，5 分钟内有效，请勿泄露给他人。");
        assertThat(log.get("content_masked").toString()).doesNotContain(code);
        assertThat(log.get("created_at")).isNotNull();
    }

    @Test
    void invalidPhoneOrSceneIsRejectedWithoutSending() throws Exception {
        int before = sms.sent.size();
        for (String phone : List.of("", "12345678901", "1380013800", "138001380000", "abcdefghijk")) {
            mvc.perform(post(mall(shopA, "/auth/sms-code")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"phone\":\"" + phone + "\",\"scene\":\"LOGIN\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(100001))
                    .andExpect(jsonPath("$.data.errors[0].field").value("phone"));
        }
        mvc.perform(post(mall(shopA, "/auth/sms-code")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + newPhone() + "\"}"))
                .andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("scene"));
        mvc.perform(post(mall(shopA, "/auth/sms-code")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + newPhone() + "\",\"scene\":\"RESET_PASSWORD\"}"))
                .andExpect(jsonPath("$.code").value(100002));

        assertThat(sms.sent).hasSize(before);
    }

    // ---------- 频控 ----------

    @Test
    void samePhoneCanOnlyRequestOnceEvery60Seconds() throws Exception {
        String phone = newPhone();
        sendCode(shopA, phone);

        clock.advance(Duration.ofSeconds(20));
        mvc.perform(sendCodeRequest(shopA, phone, newIp()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(122001))
                .andExpect(jsonPath("$.msg").value("发送过于频繁，请 40 秒后再试"))
                .andExpect(jsonPath("$.data.retryAfterSeconds").value(40));
        // 换一家店铺也一样：频控按手机号，不按店铺
        mvc.perform(sendCodeRequest(shopB, phone, newIp())).andExpect(jsonPath("$.code").value(122001));
        assertThat(sms.to(phone)).hasSize(1);

        clock.advance(Duration.ofSeconds(39));
        mvc.perform(sendCodeRequest(shopA, phone, newIp())).andExpect(jsonPath("$.code").value(122001));

        clock.advance(Duration.ofSeconds(1));
        mvc.perform(sendCodeRequest(shopA, phone, newIp())).andExpect(jsonPath("$.code").value(0));
        assertThat(sms.to(phone)).hasSize(2);
    }

    @Test
    void samePhoneIsLimitedTo10PerDayAndResetsNextDay() throws Exception {
        String phone = newPhone();
        // 从当天 00:10 开始，10 次都落在同一个自然日
        LocalDateTime now = LocalDateTime.now(clock);
        clock.advance(Duration.between(now, now.toLocalDate().plusDays(1).atTime(0, 10)));

        for (int i = 0; i < 10; i++) {
            mvc.perform(sendCodeRequest(shopA, phone, newIp())).andExpect(jsonPath("$.code").value(0));
            clock.advance(Duration.ofSeconds(61));
        }
        mvc.perform(sendCodeRequest(shopA, phone, newIp()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(122002))
                .andExpect(jsonPath("$.msg").value("该手机号今日获取验证码次数已达上限"));
        assertThat(sms.to(phone)).hasSize(10);
        // 被拒绝的请求不产生新验证码：第 10 次的验证码仍然可用
        loginRequest(shopA, phone, sms.lastCode(phone)).andExpect(jsonPath("$.code").value(0));

        // 第二天恢复
        clock.advance(Duration.ofHours(24));
        mvc.perform(sendCodeRequest(shopA, phone, newIp())).andExpect(jsonPath("$.code").value(0));
        assertThat(sms.to(phone)).hasSize(11);
    }

    @Test
    void sameIpIsLimitedTo50PerHourAcrossPhones() throws Exception {
        String ip = newIp();
        // 对齐到整点后 1 分钟，保证 51 次请求在同一个小时窗口里
        LocalDateTime now = LocalDateTime.now(clock);
        clock.advance(Duration.between(now, now.withMinute(0).withSecond(0).withNano(0).plusHours(1).plusMinutes(1)));

        for (int i = 0; i < 50; i++) {
            mvc.perform(sendCodeRequest(shopA, newPhone(), ip)).andExpect(jsonPath("$.code").value(0));
        }
        String blocked = newPhone();
        mvc.perform(sendCodeRequest(shopA, blocked, ip))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(122003));
        assertThat(sms.to(blocked)).isEmpty();
        // 被 IP 拦下的请求不占用手机号的额度：换个 IP 立刻能发
        mvc.perform(sendCodeRequest(shopA, blocked, newIp())).andExpect(jsonPath("$.code").value(0));

        // 下一个小时恢复
        clock.advance(Duration.ofHours(1));
        mvc.perform(sendCodeRequest(shopA, newPhone(), ip)).andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void concurrentRequestsForTheSamePhoneSendExactlyOneSms() throws Exception {
        String phone = newPhone();
        int threads = 12;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    MvcResult result = mvc.perform(sendCodeRequest(shopA, phone, newIp())).andReturn();
                    return json.readTree(result.getResponse().getContentAsString()).get("code").asInt();
                }));
            }
            start.countDown();
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> future : futures) {
                codes.add(future.get(30, TimeUnit.SECONDS));
            }

            assertThat(codes).filteredOn(code -> code == 0).hasSize(1);
            assertThat(codes).filteredOn(code -> code == 122001).hasSize(threads - 1);
            assertThat(sms.to(phone)).hasSize(1);
            assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_sms_log WHERE phone = ?").param(phone).query(Long.class).single()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void channelFailureIsReportedLoggedAndDoesNotBlockAnImmediateRetry() throws Exception {
        String phone = newPhone();
        sms.failing = true;
        mvc.perform(sendCodeRequest(shopA, phone, newIp()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(129001))
                .andExpect(jsonPath("$.msg").value("短信发送失败，请稍后再试"));
        assertThat(jdbc.sql("SELECT status FROM sys_sms_log WHERE phone = ?").param(phone).query(String.class).single())
                .isEqualTo("FAILED");
        assertThat(redis.hasKey("sms:code:LOGIN:" + phone)).isFalse();

        sms.failing = false;
        mvc.perform(sendCodeRequest(shopA, phone, newIp())).andExpect(jsonPath("$.code").value(0));
        loginRequest(shopA, phone, sms.lastCode(phone)).andExpect(jsonPath("$.code").value(0));
    }

    // ---------- 登录 ----------

    @Test
    void firstLoginRegistersTheCustomerAndReturnsAWorkingToken() throws Exception {
        String phone = newPhone();
        String code = sendCode(shopA, phone);

        MvcResult result = loginRequest(shopA, phone, code)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.customer.phone").value(phone.substring(0, 3) + "****" + phone.substring(7)))
                .andExpect(jsonPath("$.data.customer.nickname").value("用户" + phone.substring(7)))
                .andExpect(jsonPath("$.data.customer.avatarKey").value((Object) null))
                .andReturn();
        JsonNode data = data(result);
        String token = data.get("token").asString();
        // ID 按接口约定是字符串
        assertThat(data.get("customer").get("id").isString()).isTrue();
        long customerId = Long.parseLong(data.get("customer").get("id").asString());

        Map<String, Object> row = customerRow(phone);
        assertThat(row.get("id")).isEqualTo(customerId);
        assertThat(row.get("status")).isEqualTo("ACTIVE");
        assertThat(row.get("created_at")).isNotNull();

        // 顾客 token 与商户无关
        assertThat(tokens.decoder(com.chainstore.common.security.Realm.CUSTOMER).decode(token).getClaims())
                .containsEntry("realm", "CUSTOMER").containsEntry("sub", Long.toString(customerId))
                .doesNotContainKey("merchantId");
        mvc.perform(get(mall(shopA, "/me")).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(Long.toString(customerId)))
                .andExpect(jsonPath("$.data.phone").value(phone.substring(0, 3) + "****" + phone.substring(7)));
    }

    @Test
    void samePhoneInTwoMerchantsShopsIsTheSameCustomerAndEachLoginEmitsAnEventForItsMerchant() throws Exception {
        String phone = newPhone();

        Session inA = login(shopA, phone);
        clock.advance(Duration.ofSeconds(61));
        Session inB = login(shopB, phone);

        assertThat(inB.customerId()).isEqualTo(inA.customerId());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM auth_customer WHERE phone = ?").param(phone).query(Long.class).single()).isEqualTo(1);

        // 在 A 店拿到的 token 在 B 店同样可用，看到的是同一个人
        mvc.perform(get(mall(shopB, "/me")).header("Authorization", inA.bearer()))
                .andExpect(jsonPath("$.data.id").value(Long.toString(inA.customerId())));

        // 领域事件 CustomerLoggedInShop(customerId, merchantId)：每次登录一条，商户是登录所在店铺
        List<Map<String, Object>> events = loginEvents(inA.customerId());
        assertThat(events).hasSize(2);
        assertThat(events).extracting(e -> e.get("merchant_id")).containsExactly(MERCHANT_A, MERCHANT_B);
        assertThat(events).extracting(e -> e.get("payload_merchant_id"))
                .containsExactly(Long.toString(MERCHANT_A), Long.toString(MERCHANT_B));
        assertThat(events).allSatisfy(e -> assertThat(e.get("status")).isEqualTo("PENDING"));
    }

    @Test
    void codeIsSingleUse() throws Exception {
        String phone = newPhone();
        String code = sendCode(shopA, phone);

        loginRequest(shopA, phone, code).andExpect(jsonPath("$.code").value(0));
        loginRequest(shopA, phone, code)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(122004))
                .andExpect(jsonPath("$.msg").value("验证码错误或已过期"))
                .andExpect(jsonPath("$.data").value((Object) null));
    }

    @Test
    void wrongCodeFailsAndFiveWrongAttemptsVoidTheCode() throws Exception {
        String phone = newPhone();
        String code = sendCode(shopA, phone);
        String wrong = code.equals("000000") ? "000001" : "000000";

        for (int i = 0; i < 4; i++) {
            loginRequest(shopA, phone, wrong).andExpect(jsonPath("$.code").value(122004));
        }
        assertThat(redis.hasKey("sms:code:LOGIN:" + phone)).as("错 4 次，验证码还在").isTrue();
        loginRequest(shopA, phone, wrong).andExpect(jsonPath("$.code").value(122004));
        assertThat(redis.hasKey("sms:code:LOGIN:" + phone)).as("错 5 次，验证码作废").isFalse();

        // 这时即使输入正确的验证码也不行，必须重新获取
        loginRequest(shopA, phone, code).andExpect(jsonPath("$.code").value(122004));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM auth_customer WHERE phone = ?").param(phone).query(Long.class).single()).isZero();
    }

    @Test
    void codeExpiresAfterFiveMinutes() throws Exception {
        String stillValid = newPhone();
        String codeA = sendCode(shopA, stillValid);
        clock.advance(Duration.ofMinutes(5).minusSeconds(2));
        loginRequest(shopA, stillValid, codeA).andExpect(jsonPath("$.code").value(0));
        clock.reset();

        String expired = newPhone();
        String codeB = sendCode(shopA, expired);
        clock.advance(Duration.ofMinutes(5));
        loginRequest(shopA, expired, codeB).andExpect(jsonPath("$.code").value(122004));
    }

    @Test
    void aNewCodeReplacesThePreviousOne() throws Exception {
        String phone = newPhone();
        String first = sendCode(shopA, phone);
        clock.advance(Duration.ofSeconds(61));
        String second = sendCode(shopA, phone);

        if (!first.equals(second)) {
            loginRequest(shopA, phone, first).andExpect(jsonPath("$.code").value(122004));
        }
        loginRequest(shopA, phone, second).andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void codeForOnePhoneCannotBeUsedForAnother() throws Exception {
        String phone = newPhone();
        String other = newPhone();
        String code = sendCode(shopA, phone);
        sendCode(shopA, other);

        if (!code.equals(sms.lastCode(other))) {
            loginRequest(shopA, other, code).andExpect(jsonPath("$.code").value(122004));
        }
        // 没获取过验证码的手机号
        loginRequest(shopA, newPhone(), code).andExpect(jsonPath("$.code").value(122004));
        loginRequest(shopA, phone, code).andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void loginRequestIsValidated() throws Exception {
        loginRequest(shopA, "123", "123456").andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("phone"));
        loginRequest(shopA, newPhone(), "12345").andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("code"))
                .andExpect(jsonPath("$.data.errors[0].message").value("验证码是 6 位数字"));
        loginRequest(shopA, newPhone(), "abcdef").andExpect(jsonPath("$.code").value(100001));
    }

    // ---------- 店铺、账号状态 ----------

    @Test
    void unknownShopIsNotFoundAndSuspendedShopIsClosedOnEveryEndpoint() throws Exception {
        String phone = newPhone();
        Session session = login(shopA, phone);
        int sentBefore = sms.sent.size();

        // 店铺不存在（含格式不对的 shopCode）→ 113001；已停用 → 111001。错误码来自平台模块
        record Case(String shop, int code, String msg) {
        }
        for (Case c : List.of(new Case("no-such-shop", 113001, "店铺不存在"), new Case("bad code!", 113001, "店铺不存在"),
                new Case(suspendedShop, 111001, "店铺暂停营业"))) {
            mvc.perform(sendCodeRequest(c.shop(), newPhone(), newIp()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(c.code()))
                    .andExpect(jsonPath("$.msg").value(c.msg()))
                    .andExpect(jsonPath("$.data").value((Object) null));
            loginRequest(c.shop(), phone, "123456").andExpect(jsonPath("$.code").value(c.code()));
            mvc.perform(get(mall(c.shop(), "/me")).header("Authorization", session.bearer()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(c.code()));
            mvc.perform(get(mall(c.shop(), "/addresses")).header("Authorization", session.bearer()))
                    .andExpect(jsonPath("$.code").value(c.code()));
        }
        assertThat(sms.sent).hasSize(sentBefore);
    }

    @Test
    void disabledCustomerCannotLogInAndExistingTokenStopsWorking() throws Exception {
        String phone = newPhone();
        Session session = login(shopA, phone);
        jdbc.sql("UPDATE auth_customer SET status = 'DISABLED' WHERE id = ?").param(session.customerId()).update();

        clock.advance(Duration.ofSeconds(61));
        String code = sendCode(shopA, phone);
        loginRequest(shopA, phone, code)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(121001))
                .andExpect(jsonPath("$.data").value((Object) null));
        // 没有登录成功就没有新的登录事件
        assertThat(loginEvents(session.customerId())).hasSize(1);

        mvc.perform(get(mall(shopA, "/me")).header("Authorization", session.bearer()))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(101001));
        mvc.perform(get(mall(shopA, "/addresses")).header("Authorization", session.bearer()))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(mall(shopA, "/addresses")).header("Authorization", session.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverName\":\"张三\",\"receiverPhone\":\"13800138000\",\"provinceCode\":\"110000\","
                                + "\"cityCode\":\"110100\",\"districtCode\":\"110101\",\"detail\":\"某街 1 号\"}"))
                .andExpect(status().isUnauthorized());
    }

    // ---------- 资料 ----------

    @Test
    void profileRequiresACustomerToken() throws Exception {
        mvc.perform(get(mall(shopA, "/me"))).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(101001));
        // 商户端、平台端的 token 在 C 端无效（密钥不同）
        mvc.perform(get(mall(shopA, "/me")).header("Authorization", merchantToken(MERCHANT_A))).andExpect(status().isUnauthorized());
        mvc.perform(get(mall(shopA, "/me")).header("Authorization", platformToken())).andExpect(status().isUnauthorized());
        mvc.perform(put(mall(shopA, "/me")).contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"x\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void customerCanUpdateNicknameAndAvatarAndOnlyTheirOwn() throws Exception {
        Session me = login(shopA, newPhone());
        Session other = login(shopA, newPhone());
        String otherNickname = jdbc.sql("SELECT nickname FROM auth_customer WHERE id = ?").param(other.customerId())
                .query(String.class).single();

        mvc.perform(put(mall(shopA, "/me")).header("Authorization", me.bearer()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"  林知夏  \",\"avatarKey\":\"avatar/2026/12/a1b2.png\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.nickname").value("林知夏"))
                .andExpect(jsonPath("$.data.avatarKey").value("avatar/2026/12/a1b2.png"));
        // 在另一家店看到的是同一份资料（账号是平台级的）
        mvc.perform(get(mall(shopB, "/me")).header("Authorization", me.bearer()))
                .andExpect(jsonPath("$.data.nickname").value("林知夏"));

        // 整体更新：不传 avatarKey 即清空头像
        mvc.perform(put(mall(shopA, "/me")).header("Authorization", me.bearer()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"知夏\"}"))
                .andExpect(jsonPath("$.data.nickname").value("知夏"))
                .andExpect(jsonPath("$.data.avatarKey").value((Object) null));

        Map<String, Object> row = jdbc.sql("SELECT * FROM auth_customer WHERE id = ?").param(me.customerId()).query().singleRow();
        assertThat(row.get("nickname")).isEqualTo("知夏");
        assertThat(row.get("avatar_key")).isNull();
        assertThat(row.get("updated_by")).isEqualTo(me.customerId());
        // 别人的资料没有被动到
        assertThat(jdbc.sql("SELECT nickname FROM auth_customer WHERE id = ?").param(other.customerId()).query(String.class).single())
                .isEqualTo(otherNickname);
    }

    @Test
    void profileUpdateIsValidated() throws Exception {
        Session me = login(shopA, newPhone());

        mvc.perform(put(mall(shopA, "/me")).header("Authorization", me.bearer()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"   \"}"))
                .andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("nickname"));
        mvc.perform(put(mall(shopA, "/me")).header("Authorization", me.bearer()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"" + "字".repeat(21) + "\"}"))
                .andExpect(jsonPath("$.code").value(100001));
        mvc.perform(put(mall(shopA, "/me")).header("Authorization", me.bearer()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"" + "字".repeat(20) + "\"}"))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(put(mall(shopA, "/me")).header("Authorization", me.bearer()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"ok\",\"avatarKey\":\"https://evil.example/x.png\"}"))
                .andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("avatarKey"));
    }
}
