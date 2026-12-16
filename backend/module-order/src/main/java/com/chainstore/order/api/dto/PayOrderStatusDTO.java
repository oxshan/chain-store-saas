package com.chainstore.order.api.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 支付收银台与支付结果页使用的 PAY 级订单及首张 SHOP 订单履约摘要。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PayOrderStatusDTO {

    private Long payOrderId;

    /** PAY 级 18 位订单号。 */
    private String payOrderNo;

    /** 关联首张 SHOP 级订单 ID（按 ID 升序）。 */
    private Long shopOrderId;

    /** 关联首张 SHOP 级 18 位订单号。 */
    private String shopOrderNo;

    private Long merchantId;

    private Long customerId;

    /** 订单实付总额（分）。 */
    private Long payAmount;

    /** PAY 级订单当前状态（CREATED / PAID / CANCELED 等）。 */
    private OrderStatus status;

    /** 未支付自动取消时刻（Asia/Shanghai），非 CREATED 时可为 null。 */
    private LocalDateTime expiredAt;

    /** 支付成功时刻（Asia/Shanghai），未支付时为 null。 */
    private LocalDateTime paidAt;

    /** 履约方式：EXPRESS / PICKUP。 */
    private String fulfillmentType;

    /** 自提门店名称（仅 PICKUP 有值）。 */
    private String pickupLocationName;

    /** 自提日期（仅 PICKUP 有值）。 */
    private LocalDate pickupDate;

    /** 自提时段开始时间（仅 PICKUP 有值）。 */
    private LocalTime pickupSlotStart;

    /** 自提时段结束时间（仅 PICKUP 有值）。 */
    private LocalTime pickupSlotEnd;

    /** 预计发货日期（仅 EXPRESS 预订商品有值）。 */
    private LocalDate expectedShipDate;
}
