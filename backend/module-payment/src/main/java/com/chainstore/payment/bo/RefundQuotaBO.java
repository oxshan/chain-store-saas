package com.chainstore.payment.bo;

import java.math.BigInteger;
import lombok.Data;

@Data
public class RefundQuotaBO {
    private Long payOrderId;
    private Long paymentId;
    private Long paidAmount;
    private Long refundedAmount;
    private BigInteger pendingAmount;
}
