package com.chainstore.order.api.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 发起支付时的 PAY 级订单快照，所有字段必填。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PayOrderSummaryDTO {

    private Long payOrderId;

    /** PAY 级 18 位订单号，与每次支付尝试的 payNo 区分。 */
    private String payOrderNo;

    private Long merchantId;

    private Long customerId;

    /** 订单实付总额（分），等于全部 SHOP 实付之和，已含运费。 */
    private Long payAmount;

    /** 未支付自动取消时刻（Asia/Shanghai）。 */
    private LocalDateTime expiredAt;

    /** 查询成功时为 {@link OrderStatus#CREATED}。 */
    private OrderStatus status;
}
