package com.chainstore.auth.service;

import com.chainstore.common.security.StaffAccess;
import java.util.Set;

/** 商户员工的实时权限（角色、门店范围、权限点），每个商户后台请求加载一次。 */
public interface StaffAccessService {

    /** 当前商户上下文里的员工权限；员工不存在（含属于别的商户）、员工或账号已停用时返回 null。 */
    StaffAccess load(long staffId);

    /** 员工分配的库存点（all_locations = 1 的员工没有记录）。 */
    Set<Long> locationIdsOf(long staffId);
}
