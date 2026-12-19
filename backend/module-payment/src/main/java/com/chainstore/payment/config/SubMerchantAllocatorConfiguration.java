package com.chainstore.payment.config;

import com.chainstore.payment.service.SubMerchantRegistrar;
import com.chainstore.payment.service.impl.PlaceholderSubMerchantAllocator;
import com.chainstore.payment.service.impl.WechatMockSubMerchantAllocator;
import com.chainstore.platform.api.SubMerchantAllocator;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;
import tools.jackson.databind.json.JsonMapper;

/**
 * 装配子商户号分配器（{@link SubMerchantAllocator}）与存量补登记器（{@link SubMerchantRegistrar}）。
 *
 * <ul>
 *   <li>当 {@code chainstore.payment.provider=wechat}（默认）且 {@code chainstore.payment.wechat.mock-sub-merchant=true}（默认）时，
 *       装配 {@link WechatMockSubMerchantAllocator} 对接模拟服务的 {@code POST /mock/v1/sub-merchants}；</li>
 *   <li>其他情况（例如测试环境 {@code provider=none}，或生产对接真实微信时设置 {@code mock-sub-merchant=false}），
 *       回退到 {@link PlaceholderSubMerchantAllocator} 与 no-op {@link SubMerchantRegistrar}。</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WechatPayProperties.class)
public class SubMerchantAllocatorConfiguration {

    @Bean
    @Primary
    @Conditional(MockSubMerchantEnabledCondition.class)
    public WechatMockSubMerchantAllocator wechatMockSubMerchantAllocator(
            WechatPayProperties properties, Clock clock) {
        // 微信支付模拟渠道协议要求整型字段输出为标准 JSON Number，
        // 不得复用面向前端注册了 ApiJacksonModule（Long 转字符串防 JS 精度丢失）的 Spring 全局 JsonMapper。
        JsonMapper channelJsonMapper = JsonMapper.builder().build();
        return new WechatMockSubMerchantAllocator(properties, channelJsonMapper, clock);
    }

    @Bean
    @Conditional(MockSubMerchantDisabledCondition.class)
    public SubMerchantAllocator placeholderSubMerchantAllocator() {
        return new PlaceholderSubMerchantAllocator();
    }

    @Bean
    @Conditional(MockSubMerchantDisabledCondition.class)
    public SubMerchantRegistrar noopSubMerchantRegistrar() {
        return (subMchid, name) -> {
        };
    }

    private static boolean isMockSubMerchantEnabled(Environment environment) {
        String provider = environment.getProperty("chainstore.payment.provider", "wechat");
        boolean mockSubMerchant = environment.getProperty("chainstore.payment.wechat.mock-sub-merchant", Boolean.class, true);
        return "wechat".equalsIgnoreCase(provider.trim()) && mockSubMerchant;
    }

    static final class MockSubMerchantEnabledCondition implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return isMockSubMerchantEnabled(context.getEnvironment());
        }
    }

    static final class MockSubMerchantDisabledCondition implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return !isMockSubMerchantEnabled(context.getEnvironment());
        }
    }
}
