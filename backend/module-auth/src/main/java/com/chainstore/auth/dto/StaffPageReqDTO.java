package com.chainstore.auth.dto;

import com.chainstore.auth.api.StaffRole;
import com.chainstore.auth.enums.StaffStatus;
import com.chainstore.common.web.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 员工列表查询。 */
@Data
@EqualsAndHashCode(callSuper = false)
public class StaffPageReqDTO extends PageQuery {

    @Schema(description = "手机号或姓名")
    private String keyword;
    private StaffRole role;
    private StaffStatus status;
    @Schema(description = "只看分配了该门店的员工（老板、管理员不在结果里）")
    private Long storeId;
}