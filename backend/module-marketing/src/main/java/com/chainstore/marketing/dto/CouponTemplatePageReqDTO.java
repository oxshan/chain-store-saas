package com.chainstore.marketing.dto;

import com.chainstore.common.web.PageQuery;
import com.chainstore.marketing.enums.ActivityStatus;
import com.chainstore.marketing.enums.CouponType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "优惠券模板分页查询参数")
public class CouponTemplatePageReqDTO extends PageQuery {

    @Schema(description = "状态：ACTIVE / STOPPED")
    private ActivityStatus status;

    @Schema(description = "券类型：AMOUNT_OFF / DISCOUNT")
    private CouponType type;

    @Schema(description = "名称关键词")
    private String keyword;
}
