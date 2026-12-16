package com.chainstore.payment.internal.wechat;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.payment.api.ChannelNotification;
import com.chainstore.payment.api.ChannelOrder;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.NotificationRequest;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.api.PrepayCommand;
import com.chainstore.payment.api.PrepayResult;
import com.chainstore.payment.api.RefundCommand;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** 渠道的装配：按配置创建、配置不完整时启动失败、可以关掉或替换。 */
class PaymentChannelConfigurationTest {

    private static final TestKeys MERCHANT = TestKeys.generate("merchant");
    private static final TestKeys PLATFORM = TestKeys.generate("platform");

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PaymentChannelConfiguration.class)
            .withBean(JsonMapper.class, () -> JsonMapper.builder().build())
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
    void wechatChannelIsTheDefault() {
        configured().run(context -> {
            assertThat(context).getBean(PaymentChannel.class).isInstanceOf(WechatPartnerChannel.class);
            WechatPayProperties props = context.getBean(WechatPayProperties.class);
            assertThat(props.notifyUrl()).isEqualTo(WechatPayProperties.DEFAULT_NOTIFY_URL);
            assertThat(props.mockSubMerchant()).isTrue();
        });
        configured().withPropertyValues("chainstore.payment.provider=wechat")
                .run(context -> assertThat(context).hasSingleBean(WechatPartnerChannel.class));
    }

    @Test
    void wechatPropertiesSupportCustomNotifyUrlAndDisablingMockSubMerchant() {
        configured().withPropertyValues(
                        "chainstore.payment.wechat.notify-url=https://shop.example.com/api/callback/v1/payments/wechat",
                        "chainstore.payment.wechat.mock-sub-merchant=false")
                .run(context -> {
                    WechatPayProperties props = context.getBean(WechatPayProperties.class);
                    assertThat(props.notifyUrl()).isEqualTo("https://shop.example.com/api/callback/v1/payments/wechat");
                    assertThat(props.mockSubMerchant()).isFalse();
                });
    }

    @Test
    void startupFailsWhenSecretsAreMissing() {
        runner.withPropertyValues("chainstore.payment.wechat.base-url=http://localhost:8091",
                        "chainstore.payment.wechat.sp-mchid=1900000001", "chainstore.payment.wechat.sp-appid=wxmock0000000000")
                .run(context -> assertThat(context).hasFailed().getFailure().rootCause()
                        .isInstanceOf(IllegalStateException.class).hasMessageContaining("WECHATPAY_API_V3_KEY"));
    }

    @Test
    void channelCanBeSwitchedOff() {
        runner.withPropertyValues("chainstore.payment.provider=none")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(PaymentChannel.class));
    }

    @Test
    void testsSwitchTheDefaultOffAndProvideTheirOwnChannel() {
        runner.withPropertyValues("chainstore.payment.provider=none").withUserConfiguration(FakeChannelConfig.class)
                .run(context -> assertThat(context).hasNotFailed().getBean(PaymentChannel.class).isInstanceOf(FakeChannel.class));
    }

    @Configuration(proxyBeanMethods = false)
    static class FakeChannelConfig {
        @Bean
        PaymentChannel fakeChannel() {
            return new FakeChannel();
        }
    }

    static class FakeChannel implements PaymentChannel {
        @Override
        public PrepayResult prepay(PrepayCommand command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ChannelOrder queryOrder(String subMerchantId, String payNo) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void closeOrder(String subMerchantId, String payNo) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ChannelRefund refund(RefundCommand command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ChannelRefund queryRefund(String subMerchantId, String refundNo) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ChannelNotification parseNotification(NotificationRequest request) {
            throw new UnsupportedOperationException();
        }
    }
}
