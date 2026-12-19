package com.chainstore.payment.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.chainstore.payment.service.SubMerchantRegistrar;
import com.chainstore.payment.service.impl.PlaceholderSubMerchantAllocator;
import com.chainstore.payment.service.impl.WechatMockSubMerchantAllocator;
import com.chainstore.payment.support.TestKeys;
import com.chainstore.platform.api.SubMerchantAllocator;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * {@link SubMerchantAllocatorConfiguration} 条件装配测试：
 * 验证 {@code provider=wechat}（默认）、{@code provider=none}、{@code mock-sub-merchant=false} 三种模式下的 Bean 装配与兜底。
 */
class SubMerchantAllocatorConfigurationTest {

    private static final TestKeys MERCHANT = TestKeys.generate("merchant");
    private static final TestKeys PLATFORM = TestKeys.generate("platform");

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(SubMerchantAllocatorConfiguration.class)
            .withBean(Clock.class, Clock::systemUTC);

    private ApplicationContextRunner configured() {
        return runner.withPropertyValues(
                "chainstore.payment.wechat.base-url=http://localhost:8091",
                "chainstore.payment.wechat.sp-mchid=1900000001",
                "chainstore.payment.wechat.sp-appid=wxmock0000000000",
                "chainstore.payment.wechat.api-v3-key=0123456789abcdef0123456789abcdef",
                "chainstore.payment.wechat.merchant-private-key=" + MERCHANT.privateKeyPem(),
                "chainstore.payment.wechat.merchant-certificate=" + MERCHANT.certificatePem(),
                "chainstore.payment.wechat.platform-certificate=" + PLATFORM.certificatePem());
    }

    @Test
    void wechatProviderEnablesMockSubMerchantAllocatorByDefault() {
        configured().run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(SubMerchantAllocator.class);
            assertThat(context).hasSingleBean(SubMerchantRegistrar.class);
            SubMerchantAllocator allocator = context.getBean(SubMerchantAllocator.class);
            SubMerchantRegistrar registrar = context.getBean(SubMerchantRegistrar.class);
            assertThat(allocator).isInstanceOf(WechatMockSubMerchantAllocator.class);
            assertThat(registrar).isSameAs(allocator);
        });

        configured().withPropertyValues(
                "chainstore.payment.provider=wechat",
                "chainstore.payment.wechat.mock-sub-merchant=true")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).getBean(SubMerchantAllocator.class).isInstanceOf(WechatMockSubMerchantAllocator.class);
                    assertThat(context).getBean(SubMerchantRegistrar.class).isInstanceOf(WechatMockSubMerchantAllocator.class);
                });
    }

    @Test
    void providerNoneFallsBackToPlaceholderAndNoopWithoutWechatSecrets() {
        runner.withPropertyValues("chainstore.payment.provider=none")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(SubMerchantAllocator.class);
                    assertThat(context).hasSingleBean(SubMerchantRegistrar.class);
                    SubMerchantAllocator allocator = context.getBean(SubMerchantAllocator.class);
                    SubMerchantRegistrar registrar = context.getBean(SubMerchantRegistrar.class);
                    assertThat(allocator).isInstanceOf(PlaceholderSubMerchantAllocator.class);
                    assertThat(allocator.allocate("orange")).isEqualTo("MOCK-orange");
                    assertThat(registrar).isNotInstanceOf(WechatMockSubMerchantAllocator.class);
                    assertThatCode(() -> registrar.ensureRegistered("MOCK-orange", "橙子店")).doesNotThrowAnyException();
                });
    }

    @Test
    void mockSubMerchantFalseFallsBackToPlaceholderAndNoop() {
        configured().withPropertyValues(
                "chainstore.payment.provider=wechat",
                "chainstore.payment.wechat.mock-sub-merchant=false")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(SubMerchantAllocator.class);
                    assertThat(context).hasSingleBean(SubMerchantRegistrar.class);
                    assertThat(context).getBean(SubMerchantAllocator.class).isInstanceOf(PlaceholderSubMerchantAllocator.class);
                    assertThat(context).getBean(SubMerchantAllocator.class).extracting(a -> a.allocate("apple"))
                            .isEqualTo("MOCK-apple");
                    SubMerchantRegistrar registrar = context.getBean(SubMerchantRegistrar.class);
                    assertThat(registrar).isNotInstanceOf(WechatMockSubMerchantAllocator.class);
                    assertThatCode(() -> registrar.ensureRegistered("MOCK-apple", "苹果店")).doesNotThrowAnyException();
                });
    }

    @Test
    void startupFailsWhenMockSubMerchantEnabledButSecretsAreMissing() {
        runner.withPropertyValues(
                "chainstore.payment.provider=wechat",
                "chainstore.payment.wechat.base-url=http://localhost:8091",
                "chainstore.payment.wechat.sp-mchid=1900000001")
                .run(context -> assertThat(context).hasFailed().getFailure().rootCause()
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("WECHATPAY_API_V3_KEY"));
    }
}
