package com.chainstore.mock.wechatpay.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 模拟支付订单（{@code pay_order}）。 */
@Data
@TableName("pay_order")
public class PayOrder {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String spMchid;
    private String spAppid;
    private String subMchid;
    private String subAppid;
    private String outTradeNo;
    private String transactionId;
    private String prepayId;
    private String tradeType;
    private String tradeState;
    private String description;
    private String attach;
    private Long total;
    private Long refunded;
    private String notifyUrl;
    private String payerOpenid;
    private LocalDateTime timeExpire;
    private LocalDateTime successTime;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
