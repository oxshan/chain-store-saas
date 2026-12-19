package com.chainstore.mock.wechatpay.dto;

import java.time.LocalDateTime;
import lombok.Data;

/** 控制台展示的退款单视图。 */
@Data
public class PayRefundRspDTO {

    private String subMchid;
    private String outRefundNo;
    private String outTradeNo;
    private String reason;
    private long refundAmount;
    private long totalAmount;
    private String status;
    private LocalDateTime createdAt;
}
