package com.chainstore.platform.dto;

import com.chainstore.common.web.PageQuery;
import com.chainstore.platform.api.MerchantStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 商户分页查询入参。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class MerchantPageReqDTO extends PageQuery {

    @Schema(description = "按状态筛选")
    private MerchantStatus status;

    @Schema(description = "按套餐筛选")
    private Long planId;

    @Schema(description = "搜索商户名称 / shopCode")
    private String keyword;
}
