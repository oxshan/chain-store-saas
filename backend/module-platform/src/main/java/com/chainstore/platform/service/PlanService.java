package com.chainstore.platform.service;

import com.chainstore.common.web.PageResult;
import com.chainstore.platform.dto.PlanPageReqDTO;
import com.chainstore.platform.dto.PlanRspDTO;
import com.chainstore.platform.dto.PlanSaveReqDTO;
import com.chainstore.platform.enums.EnableStatus;
import com.chainstore.platform.model.Plan;
import java.util.Collection;
import java.util.Map;

/** 套餐管理服务。 */
public interface PlanService {

    PageResult<PlanRspDTO> page(PlanPageReqDTO query);

    PlanRspDTO create(PlanSaveReqDTO request);

    PlanRspDTO update(long id, PlanSaveReqDTO request);

    PlanRspDTO changeStatus(long id, EnableStatus status);

    Plan require(long id);

    /** 分配给商户时用：必须存在且启用。 */
    Plan requireAssignable(long id);

    Map<Long, Plan> byIds(Collection<Long> ids);
}
