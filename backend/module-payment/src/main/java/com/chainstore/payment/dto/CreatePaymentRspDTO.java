package com.chainstore.payment.dto;

import com.chainstore.payment.enums.PaymentStatus;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端发起支付响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreatePaymentRspDTO {

    private Long paymentId;

    private String payNo;

    private Long payOrderId;

    private String payOrderNo;

    /** 应付金额（分）。 */
    private Long amount;

    private PaymentStatus status;

    private String payUrl;

    private LocalDateTime expireAt;
}
