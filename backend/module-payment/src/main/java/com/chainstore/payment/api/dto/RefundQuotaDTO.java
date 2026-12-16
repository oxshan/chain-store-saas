package com.chainstore.payment.api.dto;

import lombok.Data;

/** 成功支付的退款额度快照，金额单位为分。 */
@Data
public class RefundQuotaDTO {
    private final Long payOrderId;
    private final Long paymentId;
    private final Long paidAmount;
    private final Long refundedAmount;
    private final Long pendingAmount;
    private final Long refundableAmount;
}
