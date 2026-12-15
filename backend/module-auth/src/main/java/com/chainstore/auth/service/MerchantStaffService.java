package com.chainstore.auth.service;

import com.chainstore.auth.dto.StaffCreateReqDTO;
import com.chainstore.auth.dto.StaffPageReqDTO;
import com.chainstore.auth.dto.StaffRspDTO;
import com.chainstore.auth.dto.StaffUpdateReqDTO;
import com.chainstore.auth.enums.StaffStatus;
import com.chainstore.common.web.PageResult;

/**
 * 员工管理。老板、管理员管理全部员工（老板账号本身除外）；店长只能管理本店的店员，且只能分配店员角色、本店门店。
 * 越权（店长操作他店员工或非店员）返回 403；别的商户的员工按不存在处理（多租户插件查不到）。
 */
public interface MerchantStaffService {

    PageResult<StaffRspDTO> list(StaffPageReqDTO query);

    StaffRspDTO create(StaffCreateReqDTO request);

    /** 改角色后该员工的旧 token 失效；门店调整实时生效。 */
    StaffRspDTO update(long id, StaffUpdateReqDTO request);

    /** 停用后该员工的旧 token 立即失效（之后即使恢复，也要重新登录）。 */
    StaffRspDTO updateStatus(long id, StaffStatus status);
}
