package com.chainstore.common.security;

import java.util.Set;

/**
 * 当前商户员工的实时权限（每个商户后台请求由账号权限模块从数据库加载，不取 token 里的旧值）。
 *
 * @param staffId      商户员工 ID（auth_merchant_staff.id，同 {@link LoginUser#userId()}）
 * @param accountId    员工账号 ID（平台级，一个手机号一个）
 * @param role         OWNER / ADMIN / STORE_MANAGER / CLERK
 * @param allLocations 是否可访问全部库存点（老板、管理员）
 * @param locationIds  可访问的库存点；{@code allLocations} 为 true 时不使用
 * @param permissions  拥有的权限点
 */
public record StaffAccess(
        long staffId, long accountId, String role, boolean allLocations, Set<Long> locationIds, Set<String> permissions) {

    public StaffAccess {
        locationIds = locationIds == null ? Set.of() : Set.copyOf(locationIds);
        permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
    }

    public boolean canAccessLocation(long locationId) {
        return allLocations || locationIds.contains(locationId);
    }

    public boolean hasPermission(String permission) {
        return permissions.contains(permission);
    }
}
