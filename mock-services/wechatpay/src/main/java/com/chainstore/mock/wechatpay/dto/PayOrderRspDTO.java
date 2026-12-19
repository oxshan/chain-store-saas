package com.chainstore.mock.wechatpay.dto;

import java.time.LocalDateTime;
import lombok.Data;

/** 控制台展示的支付订单视图。 */
@Data
public class PayOrderRspDTO {

    private String subMchid;
    private String outTradeNo;
    private String transactionId;
    private String prepayId;
    private String tradeType;
    private String tradeState;
    private String description;
    private long totalAmount;
    private long refundedAmount;
    private LocalDateTime createdAt;
}
