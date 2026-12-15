package com.chainstore.common.notification;

import com.chainstore.common.sms.SmsTemplate;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 短信通知发布契约（供 F12 支付、F14 发货/核销、F15 售后等业务模块直接调用）。
 *
 * <p>必须在业务事务内调用：底层通过 {@link com.chainstore.common.mq.MqOutbox} 写入 {@code sys_mq_outbox}，
 * 事务提交后由投递器发往 RocketMQ 主题 {@code notification-sms}，消费者按 {@code eventId} 幂等发送短信。
 */
public interface NotificationPublisher {

    /**
     * 在当前业务事务中登记一条尽快发送的短信通知。
     *
     * @param eventId       全局唯一事件 ID（最长 64 字符，建议 {@code 业务类型:业务单号}），同时用于 outbox 与消费端幂等
     * @param receiverPhone 接收人手机号
     * @param template      短信模板（见 {@link SmsTemplate}）
     * @param params        模板参数，可为 null 或空
     * @return true 已登记；false 该 eventId 已登记过（幂等）
     * @throws IllegalStateException 不在事务里调用
     */
    boolean publish(String eventId, String receiverPhone, SmsTemplate template, Map<String, String> params);

    /**
     * 在当前业务事务中登记一条延时发送的短信通知（例如自提取货时间前 1 小时提醒）。
     *
     * @param eventId       全局唯一事件 ID（最长 64 字符）
     * @param receiverPhone 接收人手机号
     * @param template      短信模板
     * @param params        模板参数，可为 null 或空
     * @param deliverAt     期望投递时间（Asia/Shanghai 本地时间）；null 表示尽快投递
     * @return true 已登记；false 该 eventId 已登记过（幂等）
     * @throws IllegalStateException 不在事务里调用
     */
    boolean publishAt(String eventId, String receiverPhone, SmsTemplate template, Map<String, String> params,
            LocalDateTime deliverAt);
}
