package com.chainstore.platform.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 平台模块 Web 与安全配置。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PlatformProperties.class)
public class PlatformConfig implements WebMvcConfigurer {

    private final MerchantAccessInterceptor merchantAccessInterceptor;

    public PlatformConfig(MerchantAccessInterceptor merchantAccessInterceptor) {
        this.merchantAccessInterceptor = merchantAccessInterceptor;
    }

    /** 停用的商户：商户后台和 C 端都不可用；套餐到期的商户：C 端暂停营业，商户后台仍可登录。 */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(merchantAccessInterceptor).addPathPatterns("/api/merchant/**", "/api/mall/**");
    }

    @Bean
    public static PasswordEncoder platformPasswordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
