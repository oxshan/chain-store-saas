package com.chainstore.common.notification.enums;

/** 短信通知发送状态（{@code sys_notification_log.status}）。 */
public enum NotificationStatus {
    /** 已成功发送到短信通道。 */
    SENT,
    /** 发送失败，等待重试（或正在处理）。 */
    RETRYING,
    /** 超过最大重试次数，已放弃重试。 */
    FAILED
}
