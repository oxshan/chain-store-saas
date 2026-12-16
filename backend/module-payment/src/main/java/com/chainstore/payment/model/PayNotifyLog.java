package com.chainstore.payment.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.payment.enums.NotifyType;
import com.chainstore.payment.enums.PaymentChannelType;
import java.time.LocalDateTime;
import lombok.Data;

/** M7 支付回调日志（{@code pay_notify_log}），平台级表，无 merchant_id、无逻辑删除。 */
@Data
@TableName("pay_notify_log")
public class PayNotifyLog {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private PaymentChannelType channel;

    private NotifyType notifyType;

    private String notificationId;

    private String bizNo;

    private String rawBody;

    private Boolean signatureValid;

    private String processResult;

    private String errorMsg;

    /** 回调处理耗时（毫秒）。 */
    private Integer costMs;

    private LocalDateTime createdAt;
}
