package com.chainstore.platform.dto;

import com.chainstore.common.web.PageQuery;
import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.enums.ApplicationStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 入驻申请分页查询入参。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ApplicationPageReqDTO extends PageQuery {

    @Schema(description = "按状态筛选")
    private ApplicationStatus status;

    @Schema(description = "按经营模式筛选")
    private BusinessMode businessMode;

    @Schema(description = "搜索主体名称 / 店铺名 / 手机号")
    private String keyword;
}
