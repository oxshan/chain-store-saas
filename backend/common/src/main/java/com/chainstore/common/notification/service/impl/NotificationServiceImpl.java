package com.chainstore.common.notification.service.impl;

import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.notification.config.NotificationProperties;
import com.chainstore.common.notification.enums.NotificationStatus;
import com.chainstore.common.notification.event.SmsNotificationEvent;
import com.chainstore.common.notification.mapper.NotificationLogMapper;
import com.chainstore.common.notification.model.NotificationLog;
import com.chainstore.common.notification.service.NotificationService;
import com.chainstore.common.sms.SmsService;
import com.chainstore.common.sms.SmsTemplate;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * 短信通知消费处理实现：
 * <ol>
 *   <li>先在事务外幂等 {@code INSERT IGNORE} 初始记录（立即提交，避免并发 {@code INSERT IGNORE} 持有共享锁再升级
 *       {@code FOR UPDATE} 产生 InnoDB 死锁），再在独立事务内以 {@code SELECT ... FOR UPDATE} 串行化同一事件的并发与重投消费；</li>
 *   <li>已 {@code SENT} 或已 {@code FAILED} 的事件直接返回 {@code true}，绝不重复发送；</li>
 *   <li>发送失败累加 {@code retry_count} 并记录 {@code fail_reason}：未达上限记 {@code RETRYING} 返回 {@code false}
 *       触发 RocketMQ 重试；达到上限记 {@code FAILED} 返回 {@code true} 避免死循环。</li>
 * </ol>
 */
public class NotificationServiceImpl implements NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationServiceImpl.class);
    private static final int MAX_FAIL_REASON_LENGTH = 255;

    private final NotificationLogMapper logMapper;
    private final SmsService smsService;
    private final SnowflakeIdGenerator idGenerator;
    private final JsonMapper jsonMapper;
    private final NotificationProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public NotificationServiceImpl(
            NotificationLogMapper logMapper,
            SmsService smsService,
            SnowflakeIdGenerator idGenerator,
            JsonMapper jsonMapper,
            NotificationProperties properties,
            TransactionTemplate transactionTemplate,
            Clock clock) {
        this.logMapper = logMapper;
        this.smsService = smsService;
        this.idGenerator = idGenerator;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    @Override
    public boolean handleSmsEvent(SmsNotificationEvent event) {
        if (event == null || isBlank(event.getEventId()) || isBlank(event.getReceiverPhone()) || isBlank(event.getTemplateCode())) {
            log.error("忽略无效的短信通知事件: {}", event == null ? "null" : event.getEventId());
            return true;
        }
        Optional<SmsTemplate> templateOpt = SmsTemplate.findByCode(event.getTemplateCode());
        if (templateOpt.isEmpty()) {
            log.error("忽略未知短信模板的通知事件: eventId={} templateCode={}", event.getEventId(), event.getTemplateCode());
            return true;
        }
        SmsTemplate template = templateOpt.get();
        Map<String, String> params = event.getParams() == null ? Map.of() : event.getParams();
        LocalDateTime now = LocalDateTime.now(clock);

        NotificationLog initial = new NotificationLog();
        initial.setId(idGenerator.nextId());
        initial.setEventId(event.getEventId());
        initial.setMerchantId(event.getMerchantId());
        initial.setReceiverPhone(event.getReceiverPhone());
        initial.setTemplateCode(template.code());
        initial.setParams(serializeMaskedParams(template, params));
        initial.setStatus(NotificationStatus.RETRYING);
        initial.setRetryCount(0);
        initial.setFailReason(null);
        initial.setCreatedAt(now);
        initial.setUpdatedAt(now);
        logMapper.insertIgnore(initial);

        Boolean done = transactionTemplate.execute(status -> processLocked(event, template, params));
        return Boolean.TRUE.equals(done);
    }

    private boolean processLocked(SmsNotificationEvent event, SmsTemplate template, Map<String, String> params) {
        NotificationLog record = logMapper.selectByEventIdForUpdate(event.getEventId());
        if (record == null) {
            log.error("短信通知记录插入后未查到，稍后重试: eventId={}", event.getEventId());
            return false;
        }
        if (record.getStatus() == NotificationStatus.SENT || record.getStatus() == NotificationStatus.FAILED) {
            log.debug("短信通知已处理过，幂等跳过: eventId={} status={}", event.getEventId(), record.getStatus());
            return true;
        }
        int currentRetryCount = record.getRetryCount() == null ? 0 : record.getRetryCount();
        if (currentRetryCount >= properties.maxRetries()) {
            logMapper.updateResult(record.getId(), NotificationStatus.FAILED, currentRetryCount,
                    record.getFailReason(), LocalDateTime.now(clock));
            return true;
        }

        try {
            smsService.send(event.getReceiverPhone(), template.code(), template, params);
            logMapper.updateResult(record.getId(), NotificationStatus.SENT, currentRetryCount,
                    null, LocalDateTime.now(clock));
            return true;
        } catch (RuntimeException e) {
            int nextRetryCount = currentRetryCount + 1;
            boolean exhausted = nextRetryCount >= properties.maxRetries();
            NotificationStatus nextStatus = exhausted ? NotificationStatus.FAILED : NotificationStatus.RETRYING;
            String failReason = truncate(e.getMessage(), MAX_FAIL_REASON_LENGTH);
            logMapper.updateResult(record.getId(), nextStatus, nextRetryCount, failReason, LocalDateTime.now(clock));
            if (exhausted) {
                log.error("短信通知发送失败且已达最大重试次数，标记 FAILED: eventId={} template={} retryCount={}",
                        event.getEventId(), template.code(), nextRetryCount, e);
                return true;
            }
            log.warn("短信通知发送失败，稍后重试: eventId={} template={} retryCount={}/{}: {}",
                    event.getEventId(), template.code(), nextRetryCount, properties.maxRetries(), e.getMessage());
            return false;
        }
    }

    private String serializeMaskedParams(SmsTemplate template, Map<String, String> params) {
        if (params.isEmpty()) {
            return "{}";
        }
        Map<String, String> masked = new LinkedHashMap<>(params.size());
        for (Map.Entry<String, String> entry : params.entrySet()) {
            String key = entry.getKey();
            String value = template.sensitiveParams().contains(key) ? SmsTemplate.MASK : entry.getValue();
            masked.put(key, value);
        }
        return jsonMapper.writeValueAsString(masked);
    }

    private static String truncate(String message, int maxLength) {
        if (message == null || message.isBlank()) {
            return "短信发送失败";
        }
        return message.length() > maxLength ? message.substring(0, maxLength) : message;
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
