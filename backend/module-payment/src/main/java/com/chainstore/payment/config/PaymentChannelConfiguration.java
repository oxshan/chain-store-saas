package com.chainstore.payment.config;

import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.service.impl.WechatPartnerChannel;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * 装配支付渠道。{@code chainstore.payment.provider} 选择渠道，目前只有 {@code wechat}（默认）：
 * 微信支付服务商模式，本地和测试环境对接模拟服务，生产对接真实微信，区别只在配置。
 *
 * <p>配置不完整（缺密钥、证书不配对等）时启动失败，而不是等到第一笔支付才报错。
 * 集成测试用 {@code chainstore.payment.provider=none} 关掉默认渠道（见 application-test.yml），需要时自己提供一个 {@link PaymentChannel}。
 * 这里不用 {@code @ConditionalOnMissingBean}：普通配置类之间的处理顺序不固定，靠它替换不可靠。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WechatPayProperties.class)
public class PaymentChannelConfiguration {

    @Bean
    @ConditionalOnProperty(name = "chainstore.payment.provider", havingValue = "wechat", matchIfMissing = true)
    public PaymentChannel wechatPartnerChannel(WechatPayProperties properties, Clock clock) {
        // 微信支付 APIv3 等三方渠道协议要求 amount.total / amount.refund 等整型字段输出为 JSON Number，
        // 不得复用面向前端注册了 ApiJacksonModule（Long 转字符串防 JS 精度丢失）的 Spring 全局 JsonMapper。
        JsonMapper channelJsonMapper = JsonMapper.builder().build();
        return new WechatPartnerChannel(properties, channelJsonMapper, clock);
    }
}
