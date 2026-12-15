package com.chainstore.app.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.app.support.MutableClock;
import com.chainstore.common.sms.SmsSendException;
import com.chainstore.common.sms.SmsSender;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 顾客相关集成测试的公共部分：可拨动的时钟、记录短信的假通道（代替短信模拟服务），以及建店铺、取验证码、登录的辅助方法。
 * 每个测试用自己随机生成的手机号、IP 和店铺，互不影响。
 */
@Import(CustomerTestSupport.Config.class)
public abstract class CustomerTestSupport extends IntegrationTest {

    /** 记录发出去的短信；{@code failing = true} 时模拟通道故障。 */
    static final class RecordingSmsSender implements SmsSender {

        record Sent(String phone, String templateCode, Map<String, String> params) {
        }

        final List<Sent> sent = new CopyOnWriteArrayList<>();
        volatile boolean failing;

        @Override
        public String provider() {
            return "MOCK";
        }

        @Override
        public String send(String phone, String templateCode, Map<String, String> params) {
            if (failing) {
                throw new SmsSendException("通道故障（测试）");
            }
            sent.add(new Sent(phone, templateCode, Map.copyOf(params)));
            return "test-" + sent.size();
        }

        List<Sent> to(String phone) {
            return sent.stream().filter(s -> s.phone().equals(phone)).toList();
        }

        String lastCode(String phone) {
            List<Sent> messages = to(phone);
            assertThat(messages).as("发给 " + phone + " 的短信").isNotEmpty();
            return messages.getLast().params().get("code");
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock();
        }

        @Bean
        RecordingSmsSender recordingSmsSender() {
            return new RecordingSmsSender();
        }
    }

    private static final AtomicLong SEQ = new AtomicLong(ThreadLocalRandom.current().nextLong(10_000_000, 90_000_000));

    @Autowired
    protected RecordingSmsSender sms;
    @Autowired
    protected MutableClock clock;
    @Autowired
    protected JdbcClient jdbc;
    @Autowired
    protected JsonMapper json;
    @Autowired
    protected StringRedisTemplate redis;

    @AfterEach
    void resetClockAndSender() {
        clock.reset();
        sms.failing = false;
    }

    /** 一个没用过的手机号。 */
    protected static String newPhone() {
        return "139" + String.format("%08d", SEQ.incrementAndGet() % 100_000_000);
    }

    /** 一个没用过的客户端 IP（验证码按 IP 频控，各测试互不占用额度）。 */
    protected static String newIp() {
        long n = SEQ.incrementAndGet();
        return "10." + (n >> 16 & 0xff) + "." + (n >> 8 & 0xff) + "." + (n & 0xff);
    }

    /** 直接在 plat_merchant 里建一个店铺（商户管理功能在 F1），返回 shopCode。 */
    protected String createShop(long merchantId, String status) {
        String shopCode = "shop" + merchantId;
        jdbc.sql("DELETE FROM plat_merchant WHERE id = ?").param(merchantId).update();
        jdbc.sql("""
                INSERT INTO plat_merchant (id, shop_code, name, business_mode, inventory_mode, status, created_at, updated_at)
                VALUES (?, ?, ?, 'SINGLE', 'PER_STORE', ?, NOW(3), NOW(3))
                """).params(merchantId, shopCode, "测试店铺 " + merchantId, status).update();
        return shopCode;
    }

    protected static String mall(String shopCode, String path) {
        return "/api/mall/v1/" + shopCode + path;
    }

    protected MockHttpServletRequestBuilder sendCodeRequest(String shopCode, String phone, String ip) {
        return post(mall(shopCode, "/auth/sms-code")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\"" + phone + "\",\"scene\":\"LOGIN\"}")
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                });
    }

    /** 获取验证码并返回短信里的验证码。 */
    protected String sendCode(String shopCode, String phone) throws Exception {
        mvc.perform(sendCodeRequest(shopCode, phone, newIp()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        return sms.lastCode(phone);
    }

    protected ResultActions loginRequest(String shopCode, String phone, String code) throws Exception {
        return mvc.perform(post(mall(shopCode, "/auth/login-by-sms")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\"" + phone + "\",\"code\":\"" + code + "\"}"));
    }

    protected record Session(String token, long customerId) {

        public String bearer() {
            return "Bearer " + token;
        }
    }

    /** 走完整流程登录：获取验证码 → 登录。 */
    protected Session login(String shopCode, String phone) throws Exception {
        String code = sendCode(shopCode, phone);
        MvcResult result = loginRequest(shopCode, phone, code)
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0)).andReturn();
        JsonNode data = data(result);
        return new Session(data.get("token").asString(), Long.parseLong(data.get("customer").get("id").asString()));
    }

    protected JsonNode data(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString()).get("data");
    }
}
