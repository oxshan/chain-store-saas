package com.chainstore.common.security;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;

/**
 * 当前请求的商户员工权限（门店范围 + 权限点）。商户后台请求由账号权限模块在进入 Controller 前设置、请求结束时清除；
 * 其他线程、C 端、定时任务里没有。
 *
 * <p>门店维度的接口这样校验（越权返回 403）：
 * <pre>{@code
 * StaffContext.requireLocation(storeId);              // 单个门店
 * Optional<Set<Long>> scope = StaffContext.locationScope(); // 列表：empty = 全部门店，否则只查这些
 * }</pre>
 * 路径变量 {@code storeId} / {@code locationId} 和查询参数 {@code storeId} 已经自动校验，请求体里的门店 ID 需要自己调用。
 */
public final class StaffContext {

    private static final ThreadLocal<StaffAccess> CURRENT = new ThreadLocal<>();

    private StaffContext() {
    }

    public static Optional<StaffAccess> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    /**
     * @throws BizException 401：不是商户员工的请求
     */
    public static StaffAccess require() {
        StaffAccess access = CURRENT.get();
        if (access == null) {
            throw new BizException(CommonErrorCode.UNAUTHORIZED);
        }
        return access;
    }

    /**
     * 校验当前员工可以访问这个库存点。别的商户的库存点同样按"不可访问"处理。
     *
     * @throws BizException 403（{@code 101002}）
     */
    public static void requireLocation(long locationId) {
        if (!require().canAccessLocation(locationId)) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
    }

    /** 批量校验，任意一个不可访问就 403。 */
    public static void requireLocations(Collection<Long> locationIds) {
        StaffAccess access = require();
        for (Long id : locationIds) {
            if (id == null || !access.canAccessLocation(id)) {
                throw new BizException(CommonErrorCode.FORBIDDEN);
            }
        }
    }

    /** 列表查询的门店范围：empty = 可访问全部库存点；否则只能查这些（可能为空集合）。 */
    public static Optional<Set<Long>> locationScope() {
        StaffAccess access = require();
        return access.allLocations() ? Optional.empty() : Optional.of(access.locationIds());
    }

    /** 由账号权限模块的拦截器使用：设置后必须在请求结束时 {@link #clear()}。 */
    public static void set(StaffAccess access) {
        CURRENT.set(access);
    }

    public static void clear() {
        CURRENT.remove();
    }
}
