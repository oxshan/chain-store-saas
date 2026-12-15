package com.chainstore.platform.internal;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties(PlatformProperties.class)
class PlatformConfig implements WebMvcConfigurer {

    private final MerchantAccessInterceptor merchantAccessInterceptor;

    PlatformConfig(MerchantAccessInterceptor merchantAccessInterceptor) {
        this.merchantAccessInterceptor = merchantAccessInterceptor;
    }

    /** 停用 / 套餐到期的商户：商户后台和 C 端店铺接口都不可用。 */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(merchantAccessInterceptor).addPathPatterns("/api/merchant/**", "/api/mall/**");
    }

    @Bean
    static PasswordEncoder platformPasswordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
