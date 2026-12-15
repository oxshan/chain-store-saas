package com.chainstore.common.autoconfigure;

import com.chainstore.common.idempotent.IdempotencyInterceptor;
import com.chainstore.common.idempotent.IdempotencyResponseAdvice;
import com.chainstore.common.idempotent.IdempotencyStore;
import com.chainstore.common.web.ApiResponseWriter;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** {@code Idempotency-Key} 幂等拦截器，作用于所有 {@code /api/**} 下标注了 {@code @Idempotent} 的接口。 */
@AutoConfiguration(after = {CommonRedisAutoConfiguration.class, CommonWebAutoConfiguration.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBean(IdempotencyStore.class)
@Import(IdempotencyResponseAdvice.class)
public class CommonIdempotencyAutoConfiguration {

    @Bean
    public WebMvcConfigurer idempotencyWebMvcConfigurer(IdempotencyStore store, ApiResponseWriter writer) {
        IdempotencyInterceptor interceptor = new IdempotencyInterceptor(store, writer, "idem:");
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(interceptor).addPathPatterns("/api/**");
            }
        };
    }
}
