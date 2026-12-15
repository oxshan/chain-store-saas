package com.chainstore.common.notification.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.BaseEntity;
import com.chainstore.common.notification.enums.NotificationStatus;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 短信通知记录（{@code sys_notification_log}，平台级表，merchant_id 可空由实体显式写入）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_notification_log")
public class NotificationLog extends BaseEntity {

    private String eventId;
    private Long merchantId;
    private String receiverPhone;
    private String templateCode;
    /** 模板参数快照（JSON 字符串，敏感参数已脱敏）。 */
    private String params;
    private NotificationStatus status;
    private Integer retryCount;
    private String failReason;
}
