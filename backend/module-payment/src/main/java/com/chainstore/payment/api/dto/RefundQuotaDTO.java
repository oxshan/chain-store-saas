package com.chainstore.payment.api.dto;

import lombok.Value;

/** 成功支付的退款额度快照，金额单位为分。 */
@Value
public class RefundQuotaDTO {
    Long payOrderId;
    Long paymentId;
    Long paidAmount;
    Long refundedAmount;
    Long pendingAmount;
    Long refundableAmount;
}
