package com.chainstore.mock.wechatpay.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 模拟退款单（{@code pay_refund}）。 */
@Data
@TableName("pay_refund")
public class PayRefund {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String refundId;
    private String spMchid;
    private String subMchid;
    private String outRefundNo;
    private String outTradeNo;
    private String transactionId;
    private String reason;
    private String notifyUrl;
    private Long refund;
    private Long total;
    private String status;
    private LocalDateTime successTime;
    private LocalDateTime createdAt;
}
