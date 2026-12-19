package com.chainstore.platform.dto;

import com.chainstore.common.web.PageQuery;
import com.chainstore.platform.enums.EnableStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 套餐分页查询入参。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class PlanPageReqDTO extends PageQuery {

    @Schema(description = "按状态筛选")
    private EnableStatus status;
}
