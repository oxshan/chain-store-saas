package com.chainstore.common.sms;

import com.chainstore.common.id.SnowflakeIdGenerator;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * 发短信的入口：调用通道（{@link SmsSender}）并写发送日志 {@code sys_sms_log}（成功、失败都记）。
 *
 * <p>日志里的内容是脱敏后的（验证码等敏感参数替换为 ******）；应用日志里也不打印参数。
 * {@code sys_sms_log} 是平台级流水表，只插入、不更新。
 */
public class SmsService {

    private static final Logger log = LoggerFactory.getLogger(SmsService.class);
    private static final int MAX_CONTENT_LENGTH = 255;

    private final SmsSender sender;
    private final JdbcClient jdbc;
    private final SnowflakeIdGenerator ids;
    private final Clock clock;

    public SmsService(SmsSender sender, JdbcClient jdbc, SnowflakeIdGenerator ids, Clock clock) {
        this.sender = sender;
        this.jdbc = jdbc;
        this.ids = ids;
        this.clock = clock;
    }

    /**
     * 发送一条模板短信。
     *
     * @param phone    手机号
     * @param scene    业务场景，大写字符串（如 {@code LOGIN}），写入日志
     * @param template 模板
     * @param params   模板参数
     * @throws SmsSendException 通道发送失败（失败日志已写）
     */
    public void send(String phone, String scene, SmsTemplate template, Map<String, String> params) {
        String masked = template.renderMasked(params);
        if (masked.length() > MAX_CONTENT_LENGTH) {
            masked = masked.substring(0, MAX_CONTENT_LENGTH);
        }
        try {
            String messageId = sender.send(phone, template.code(), params);
            writeLog(phone, scene, masked, "SENT");
            log.info("短信已发送 scene={} template={} provider={} messageId={}", scene, template.code(), sender.provider(), messageId);
        } catch (SmsSendException e) {
            writeLog(phone, scene, masked, "FAILED");
            log.warn("短信发送失败 scene={} template={} provider={}: {}", scene, template.code(), sender.provider(), e.getMessage());
            throw e;
        }
    }

    private void writeLog(String phone, String scene, String contentMasked, String status) {
        jdbc.sql("""
                INSERT INTO sys_sms_log (id, phone, scene, content_masked, provider, status, created_at)
                VALUES (:id, :phone, :scene, :content, :provider, :status, :now)
                """)
                .param("id", ids.nextId())
                .param("phone", phone)
                .param("scene", scene)
                .param("content", contentMasked)
                .param("provider", sender.provider())
                .param("status", status)
                .param("now", LocalDateTime.now(clock))
                .update();
    }
}
