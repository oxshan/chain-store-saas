package com.chainstore.order.dto;

import com.chainstore.common.web.PageQuery;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.enums.OrderFulfillmentType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 商户后台店铺级订单分页查询参数。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class MerchantOrderPageReqDTO extends PageQuery {

    @Schema(description = "订单状态")
    private OrderStatus status;

    @Schema(description = "配送方式：EXPRESS / PICKUP")
    private OrderFulfillmentType fulfillmentType;

    @Schema(description = "归属门店/自提门店 ID")
    private Long locationId;

    @Schema(description = "订单号（精确或前缀）")
    private String orderNo;

    @Schema(description = "买家完整手机号（通过 CustomerApi 反查）")
    private String buyerPhone;

    @Schema(description = "下单起始时间（ISO 8601 或 yyyy-MM-dd）")
    private String createdFrom;

    @Schema(description = "下单截止时间（ISO 8601 或 yyyy-MM-dd）")
    private String createdTo;

    @Schema(description = "仅查自提超期订单（自提已付款且晚于预约时段结束）")
    private Boolean pickupOverdue;
}
