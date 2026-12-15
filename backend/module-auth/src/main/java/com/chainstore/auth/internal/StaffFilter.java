package com.chainstore.auth.internal;

import java.util.List;

/**
 * 员工列表的筛选条件（{@link MerchantStaffMapper#selectStaffPage}）。为 null 的条件不生效。
 *
 * @param keyword     手机号或姓名，已转义 LIKE 通配符
 * @param roles       只看这些角色（店长只能看店员）
 * @param locationIds 只看分配了这些门店之一的员工；非 null 时必须非空
 */
public record StaffFilter(String keyword, String role, String status, List<String> roles, List<Long> locationIds) {
}
