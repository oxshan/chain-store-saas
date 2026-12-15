package com.chainstore.common.autoconfigure;

import com.chainstore.common.web.ApiResponseWriter;
import com.chainstore.common.web.GlobalExceptionHandler;
import com.chainstore.common.web.RequestSizeLimitFilter;
import com.chainstore.common.web.TraceIdFilter;
import com.chainstore.common.web.UnifiedErrorController;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.autoconfigure.error.ErrorMvcAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.util.unit.DataSize;
import tools.jackson.databind.json.JsonMapper;

/** 统一响应体相关：traceId、请求体大小限制、全局异常处理、兜底错误输出。 */
@AutoConfiguration(before = ErrorMvcAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Import({GlobalExceptionHandler.class, UnifiedErrorController.class})
public class CommonWebAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public ApiResponseWriter apiResponseWriter(JsonMapper jsonMapper) {
        return new ApiResponseWriter(jsonMapper);
    }

    /** 最先执行，保证后面所有过滤器（包括 Spring Security）输出的日志和响应都带 traceId。 */
    @Bean
    public FilterRegistrationBean<TraceIdFilter> traceIdFilter() {
        FilterRegistrationBean<TraceIdFilter> registration = new FilterRegistrationBean<>(new TraceIdFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<RequestSizeLimitFilter> requestSizeLimitFilter(
            ApiResponseWriter writer, @Value("${chainstore.web.max-request-size:1MB}") DataSize maxSize) {
        FilterRegistrationBean<RequestSizeLimitFilter> registration =
                new FilterRegistrationBean<>(new RequestSizeLimitFilter(maxSize.toBytes(), writer));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }
}
