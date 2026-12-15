package com.chainstore.common.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 商户后台接口需要的权限点，例如 {@code @RequirePermission("member:adjust-points")}。
 *
 * <p>加在 Controller 方法或类上（方法上的优先）。角色 → 权限点的映射由账号权限模块写在代码里（第一期不做自定义角色），
 * 权限点必须是那里登记过的，否则应用启动失败。当前员工没有该权限点时返回 403（{@code 101002}）。
 * 只对 {@code /api/merchant/**} 生效。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequirePermission {

    /** 权限点，形如 {@code 资源:动作}。 */
    String value();
}
