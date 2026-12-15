package com.chainstore.marketing.dto;

import com.chainstore.common.web.CursorQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "C 端我的优惠券游标分页查询参数")
public class MallMemberCouponQueryReqDTO extends CursorQuery {

    @Schema(description = "状态页签：UNUSED / USED / EXPIRED，默认 UNUSED", defaultValue = "UNUSED")
    private String status = "UNUSED";
}
