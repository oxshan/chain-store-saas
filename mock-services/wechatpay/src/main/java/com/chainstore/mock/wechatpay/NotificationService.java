package com.chainstore.mock.wechatpay;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * 回调通知：生成报文（resource 用 APIv3 密钥加密）、带平台签名推送、失败后按节奏重试、手动重发。
 *
 * <p>与微信支付一致的地方：
 * <ul>
 *   <li>对方应答 200 或 204 算成功；其他状态码、连不上、超时（默认 5 秒）都算失败；</li>
 *   <li>失败后按配置的间隔重试（默认 15s/15s/30s/3m/10m/20m/30m/30m/30m/60m/3h/3h/3h/6h/6h），用完为止；</li>
 *   <li>每次推送都重新生成时间戳、随机串和签名；通知 ID 和报文主体不变。</li>
 * </ul>
 */
@Component
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final int MAX_RESPONSE_BODY = 1000;
    private static final int MAX_ERROR = 500;
    /** 推送进行中时把下次时间往后推这么久，防止同一条被重复领取。 */
    private static final Duration LEASE = Duration.ofMinutes(1);

    private final JdbcClient jdbc;
    private final WechatPayCrypto crypto;
    private final WechatPayProperties.Callback config;
    private final JsonMapper json;
    private final Clock clock;
    private final HttpClient http;

    public NotificationService(JdbcClient jdbc, WechatPayCrypto crypto, WechatPayProperties properties, JsonMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.crypto = crypto;
        this.config = properties.callback();
        this.json = json;
        this.clock = clock;
        this.http = HttpClient.newBuilder().connectTimeout(config.timeout()).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    public record Notification(long id, String notifyId, String eventType, String bizNo, String subMchid, String notifyUrl,
            String body, String plainResource, String status, int autoAttempts, LocalDateTime nextAttemptAt,
            LocalDateTime createdAt) {
    }

    public record Attempt(long id, long notificationId, boolean manual, String requestHeaders, Integer responseStatus,
            String responseBody, String error, boolean success, int durationMs, LocalDateTime createdAt) {
    }

    /**
     * 新建一条通知，等后台任务推送（在业务事务里调用，事务提交后才会被推送）。
     *
     * @param eventType    {@code TRANSACTION.SUCCESS} / {@code REFUND.SUCCESS}
     * @param originalType 加密前的对象类型：{@code transaction} / {@code refund}，同时用作 associated_data
     */
    public void create(String eventType, String originalType, String summary, String bizNo, String subMchid, String notifyUrl,
            Map<String, Object> resource) {
        LocalDateTime now = ApiSupport.now(clock);
        String notifyId = UUID.randomUUID().toString();
        String plain = json.writeValueAsString(resource);
        String nonce = crypto.randomNonce(12);

        Map<String, Object> encrypted = new LinkedHashMap<>();
        encrypted.put("original_type", originalType);
        encrypted.put("algorithm", "AEAD_AES_256_GCM");
        encrypted.put("ciphertext", crypto.encrypt(plain, nonce, originalType));
        encrypted.put("associated_data", originalType);
        encrypted.put("nonce", nonce);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", notifyId);
        body.put("create_time", ApiSupport.rfc3339(now));
        body.put("resource_type", "encrypt-resource");
        body.put("event_type", eventType);
        body.put("summary", summary);
        body.put("resource", encrypted);

        jdbc.sql("""
                INSERT INTO notification (notify_id, event_type, biz_no, sub_mchid, notify_url, body, plain_resource, status,
                    next_attempt_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?, ?)
                """)
                .params(notifyId, eventType, bizNo, subMchid, notifyUrl, json.writeValueAsString(body), plain, now, now, now)
                .update();
    }

    /** 推送所有到时间的通知。返回推送了几条。 */
    public int deliverDue() {
        LocalDateTime now = ApiSupport.now(clock);
        List<Notification> due = jdbc.sql("SELECT * FROM notification WHERE status = 'PENDING' AND next_attempt_at <= ? ORDER BY id LIMIT 20")
                .param(now).query(NotificationService::notification).list();
        int delivered = 0;
        for (Notification n : due) {
            // 领取：条件更新成功才推送，避免并发下同一条推两次
            int claimed = jdbc.sql("""
                    UPDATE notification SET auto_attempts = auto_attempts + 1, next_attempt_at = ?, updated_at = ?
                    WHERE id = ? AND status = 'PENDING' AND next_attempt_at <= ?
                    """).params(now.plus(LEASE), now, n.id(), now).update();
            if (claimed != 1) {
                continue;
            }
            boolean success = push(n, false);
            int attemptsDone = n.autoAttempts() + 1;
            LocalDateTime finished = ApiSupport.now(clock);
            if (success) {
                finish(n.id(), "SUCCESS", null, finished);
            } else if (attemptsDone <= config.retryIntervals().size()) {
                finish(n.id(), "PENDING", finished.plus(config.retryIntervals().get(attemptsDone - 1)), finished);
            } else {
                finish(n.id(), "FAILED", null, finished);
            }
            delivered++;
        }
        return delivered;
    }

    /**
     * 手动重发一次（不影响自动重试的节奏）。对方这次应答成功的话，还在等待重试的通知也标记为成功。
     *
     * @return 是否推送成功；通知不存在返回 empty
     */
    public Optional<Boolean> resend(String notifyId) {
        Optional<Notification> found = jdbc.sql("SELECT * FROM notification WHERE notify_id = ?").param(notifyId)
                .query(NotificationService::notification).optional();
        if (found.isEmpty()) {
            return Optional.empty();
        }
        boolean success = push(found.get(), true);
        if (success) {
            jdbc.sql("UPDATE notification SET status = 'SUCCESS', next_attempt_at = NULL, updated_at = ? WHERE id = ? AND status <> 'SUCCESS'")
                    .params(ApiSupport.now(clock), found.get().id()).update();
        }
        return Optional.of(success);
    }

    public List<Notification> recent() {
        return jdbc.sql("SELECT * FROM notification ORDER BY id DESC LIMIT " + PayStore.MAX_LIST_SIZE)
                .query(NotificationService::notification).list();
    }

    public List<Attempt> attempts(long notificationId) {
        return jdbc.sql("SELECT * FROM notify_attempt WHERE notification_id = ? ORDER BY id").param(notificationId)
                .query(NotificationService::attempt).list();
    }

    /** 推送一次并记录请求和应答。 */
    private boolean push(Notification n, boolean manual) {
        byte[] body = n.body().getBytes(StandardCharsets.UTF_8);
        String timestamp = Long.toString(clock.instant().getEpochSecond());
        String nonce = crypto.randomNonce(32);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("Wechatpay-Serial", crypto.platformSerial());
        headers.put("Wechatpay-Timestamp", timestamp);
        headers.put("Wechatpay-Nonce", nonce);
        headers.put("Wechatpay-Signature", crypto.signResponse(timestamp, nonce, body));
        headers.put("Wechatpay-Signature-Type", ApiSupport.SCHEMA);

        Integer status = null;
        String responseBody = null;
        String error = null;
        long started = System.nanoTime();
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(n.notifyUrl())).timeout(config.timeout())
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body));
            headers.forEach(request::header);
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            status = response.statusCode();
            responseBody = abbreviate(response.body(), MAX_RESPONSE_BODY);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            error = "推送被中断";
        } catch (Exception e) {
            // 连不上、超时、地址不合法等
            error = abbreviate(e.getClass().getSimpleName() + (e.getMessage() == null ? "" : "：" + e.getMessage()), MAX_ERROR);
        }
        int durationMs = (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - started) / 1_000_000);
        boolean success = status != null && (status == 200 || status == 204);
        StringBuilder headerText = new StringBuilder("POST ").append(n.notifyUrl()).append('\n');
        headers.forEach((name, value) -> headerText.append(name).append(": ").append(value).append('\n'));
        jdbc.sql("""
                INSERT INTO notify_attempt (notification_id, manual, request_headers, response_status, response_body, error,
                    success, duration_ms, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(n.id(), manual, headerText.toString(), status, responseBody, error, success, durationMs, ApiSupport.now(clock))
                .update();
        log.info("回调 {} {} -> {} {}", n.eventType(), n.bizNo(), n.notifyUrl(), success ? "成功" : "失败（" + (status != null ? "HTTP " + status : error) + "）");
        return success;
    }

    private void finish(long id, String status, LocalDateTime nextAttemptAt, LocalDateTime now) {
        // 手动重发可能已经把它标成 SUCCESS，那就不再改回去
        jdbc.sql("UPDATE notification SET status = ?, next_attempt_at = ?, updated_at = ? WHERE id = ? AND status = 'PENDING'")
                .params(status, nextAttemptAt, now, id).update();
    }

    private static String abbreviate(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() > max ? text.substring(0, max) : text;
    }

    private static Notification notification(ResultSet rs, int i) throws SQLException {
        return new Notification(rs.getLong("id"), rs.getString("notify_id"), rs.getString("event_type"), rs.getString("biz_no"),
                rs.getString("sub_mchid"), rs.getString("notify_url"), rs.getString("body"), rs.getString("plain_resource"),
                rs.getString("status"), rs.getInt("auto_attempts"), rs.getObject("next_attempt_at", LocalDateTime.class),
                rs.getObject("created_at", LocalDateTime.class));
    }

    private static Attempt attempt(ResultSet rs, int i) throws SQLException {
        int status = rs.getInt("response_status");
        return new Attempt(rs.getLong("id"), rs.getLong("notification_id"), rs.getBoolean("manual"), rs.getString("request_headers"),
                rs.wasNull() ? null : status, rs.getString("response_body"), rs.getString("error"), rs.getBoolean("success"),
                rs.getInt("duration_ms"), rs.getObject("created_at", LocalDateTime.class));
    }
}
