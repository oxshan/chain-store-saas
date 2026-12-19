package com.chainstore.payment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.chainstore.payment.config.WechatPayProperties;
import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.json.JsonMapper;

/**
 * 端到端：真实的 {@link WechatMockSubMerchantAllocator} 对接正在运行的 {@code mock-services/wechatpay}，
 * 验证子商户号分配与存量 {@code MOCK-*} 幂等补登记。环境变量同 {@link WechatPartnerChannelMockE2ETest}。
 */
@EnabledIfEnvironmentVariable(named = "WECHATPAY_E2E_BASE_URL", matches = "https?://.+")
@Timeout(60)
class WechatMockSubMerchantAllocatorMockE2ETest {

    private WechatMockSubMerchantAllocator allocator;

    @BeforeEach
    void setUp() {
        String baseUrl = System.getenv("WECHATPAY_E2E_BASE_URL").replaceAll("/+$", "");
        WechatPayProperties properties = new WechatPayProperties(
                baseUrl,
                env("WECHATPAY_SP_MCHID", "1900000001"),
                env("WECHATPAY_SP_APPID", "wxmock0000000000"),
                System.getenv("WECHATPAY_API_V3_KEY"),
                System.getenv("WECHATPAY_MCH_PRIVATE_KEY"),
                System.getenv("WECHATPAY_MCH_CERT"),
                System.getenv("WECHATPAY_PLATFORM_CERT"),
                Duration.ofSeconds(5),
                null);
        allocator = new WechatMockSubMerchantAllocator(properties, JsonMapper.builder().build(), Clock.systemUTC());
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    @Test
    void allocateAndEnsureRegisteredAgainstRunningMock() {
        String suffix = Long.toString(System.currentTimeMillis());

        String allocated = allocator.allocate("e2e-" + suffix);
        assertThat(allocated).matches("19\\d{8}");

        String legacySubMchid = "MOCK-e2e-" + suffix;
        assertThatCode(() -> allocator.ensureRegistered(legacySubMchid, "端到端补登记店")).doesNotThrowAnyException();
        assertThatCode(() -> allocator.ensureRegistered(legacySubMchid, "端到端补登记店")).doesNotThrowAnyException();
    }
}
