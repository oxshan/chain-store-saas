package com.chainstore.common.notification.service;

import com.chainstore.common.notification.event.SmsNotificationEvent;

/** 短信通知消费处理服务：负责按 {@code eventId} 幂等发送、记录 {@code sys_notification_log} 以及失败重试控制。 */
public interface NotificationService {

    /**
     * 处理一条短信通知事件。
     *
     * @param event 短信通知事件
     * @return {@code true} 表示消费完成（发送成功、已幂等跳过、非法消息丢弃或已达重试上限记为 FAILED）；
     *         {@code false} 表示本次发送失败且未达重试上限，调用方应返回 {@code FAILURE} 触发 RocketMQ 重试
     */
    boolean handleSmsEvent(SmsNotificationEvent event);
}
