package com.chainstore.auth.config;

import com.chainstore.auth.enums.Permission;
import com.chainstore.common.security.RequirePermission;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@Configuration(proxyBeanMethods = false)
class StaffAuthConfig implements WebMvcConfigurer {

    /** 排在平台模块的商户可用性检查（默认 order 0）之后：商户被停用时先返回 401，不必再查员工。 */
    static final int INTERCEPTOR_ORDER = 100;

    private final StaffAccessInterceptor interceptor;
    private final ObjectProvider<RequestMappingHandlerMapping> mappings;

    StaffAuthConfig(StaffAccessInterceptor interceptor, ObjectProvider<RequestMappingHandlerMapping> mappings) {
        this.interceptor = interceptor;
        this.mappings = mappings;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns("/api/merchant/**").order(INTERCEPTOR_ORDER);
    }

    /** 启动时检查所有 {@link RequirePermission} 用的都是登记过的权限点，写错了直接启动失败。 */
    @EventListener(ApplicationStartedEvent.class)
    void verifyDeclaredPermissions() {
        List<String> unknown = new ArrayList<>();
        mappings.orderedStream().forEach(mapping -> mapping.getHandlerMethods().values().forEach(method -> {
            for (RequirePermission declared : declared(method)) {
                if (!Permission.isKnown(declared.value())) {
                    unknown.add(method.getShortLogMessage() + " -> " + declared.value());
                }
            }
        }));
        if (!unknown.isEmpty()) {
            throw new IllegalStateException("@RequirePermission 用了未登记的权限点（见 auth 模块 Permission）：" + unknown);
        }
    }

    private static List<RequirePermission> declared(HandlerMethod method) {
        List<RequirePermission> result = new ArrayList<>(2);
        RequirePermission onMethod = AnnotatedElementUtils.findMergedAnnotation(method.getMethod(), RequirePermission.class);
        RequirePermission onType = AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), RequirePermission.class);
        if (onMethod != null) {
            result.add(onMethod);
        }
        if (onType != null) {
            result.add(onType);
        }
        return result;
    }
}
