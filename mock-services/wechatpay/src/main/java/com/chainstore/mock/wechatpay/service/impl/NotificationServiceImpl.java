package com.chainstore.mock.wechatpay.service.impl;

import com.chainstore.mock.wechatpay.config.WechatPayProperties;
import com.chainstore.mock.wechatpay.convert.WechatPayConvert;
import com.chainstore.mock.wechatpay.dto.NotificationRspDTO;
import com.chainstore.mock.wechatpay.dto.NotifyAttemptRspDTO;
import com.chainstore.mock.wechatpay.mapper.NotificationMapper;
import com.chainstore.mock.wechatpay.mapper.NotifyAttemptMapper;
import com.chainstore.mock.wechatpay.model.Notification;
import com.chainstore.mock.wechatpay.model.NotifyAttempt;
import com.chainstore.mock.wechatpay.service.NotificationService;
import com.chainstore.mock.wechatpay.service.PayService;
import com.chainstore.mock.wechatpay.service.WechatPayAuthService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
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
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** {@link NotificationService} 实现。 */
@Service
public class NotificationServiceImpl implements NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationServiceImpl.class);
    private static final int MAX_RESPONSE_BODY = 1000;
    private static final int MAX_ERROR = 500;
    private static final int DUE_BATCH = 20;
    /** 推送进行中时把下次时间往后推这么久，防止同一条被重复领取。 */
    private static final Duration LEASE = Duration.ofMinutes(1);

    private final NotificationMapper notificationMapper;
    private final NotifyAttemptMapper attemptMapper;
    private final WechatPayCrypto crypto;
    private final WechatPayProperties.Callback config;
    private final JsonMapper json;
    private final Clock clock;
    private final HttpClient http;

    public NotificationServiceImpl(NotificationMapper notificationMapper, NotifyAttemptMapper attemptMapper,
            WechatPayCrypto crypto, WechatPayProperties properties, JsonMapper json, Clock clock) {
        this.notificationMapper = notificationMapper;
        this.attemptMapper = attemptMapper;
        this.crypto = crypto;
        this.config = properties.callback();
        this.json = json;
        this.clock = clock;
        this.http = HttpClient.newBuilder().connectTimeout(config.timeout()).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Override
    public void create(String eventType, String originalType, String summary, String bizNo, String subMchid, String notifyUrl,
            Map<String, Object> resource) {
        LocalDateTime now = WechatPayJson.now(clock);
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
        body.put("create_time", WechatPayConvert.rfc3339(now));
        body.put("resource_type", "encrypt-resource");
        body.put("event_type", eventType);
        body.put("summary", summary);
        body.put("resource", encrypted);

        Notification entity = new Notification();
        entity.setNotifyId(notifyId);
        entity.setEventType(eventType);
        entity.setBizNo(bizNo);
        entity.setSubMchid(subMchid);
        entity.setNotifyUrl(notifyUrl);
        entity.setBody(json.writeValueAsString(body));
        entity.setPlainResource(plain);
        entity.setStatus("PENDING");
        entity.setAutoAttempts(0);
        entity.setNextAttemptAt(now);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        notificationMapper.insert(entity);
    }

    @Override
    public int deliverDue() {
        LocalDateTime now = WechatPayJson.now(clock);
        List<Notification> due = notificationMapper.selectDue(now, DUE_BATCH);
        int delivered = 0;
        for (Notification n : due) {
            // 领取：条件更新成功才推送，避免并发下同一条推两次
            if (notificationMapper.claimDue(n.getId(), now.plus(LEASE), now) != 1) {
                continue;
            }
            boolean success = push(n, false);
            int attemptsDone = (n.getAutoAttempts() == null ? 0 : n.getAutoAttempts()) + 1;
            LocalDateTime finished = WechatPayJson.now(clock);
            if (success) {
                finish(n.getId(), "SUCCESS", null, finished);
            } else if (attemptsDone <= config.retryIntervals().size()) {
                finish(n.getId(), "PENDING", finished.plus(config.retryIntervals().get(attemptsDone - 1)), finished);
            } else {
                finish(n.getId(), "FAILED", null, finished);
            }
            delivered++;
        }
        return delivered;
    }

    @Override
    public Optional<Boolean> resend(String notifyId) {
        Notification found = notificationMapper.selectByNotifyId(notifyId);
        if (found == null) {
            return Optional.empty();
        }
        boolean success = push(found, true);
        if (success) {
            notificationMapper.markSucceededIfNotSuccess(found.getId(), WechatPayJson.now(clock));
        }
        return Optional.of(success);
    }

    @Override
    public List<NotificationRspDTO> recent() {
        return notificationMapper.selectRecent(PayService.MAX_LIST_SIZE).stream()
                .map(WechatPayConvert::toNotificationRsp).toList();
    }

    @Override
    public List<NotifyAttemptRspDTO> attempts(long notificationId) {
        return attemptMapper.selectByNotificationId(notificationId).stream()
                .map(WechatPayConvert::toAttemptRsp).toList();
    }

    /** 推送一次并记录请求和应答。 */
    private boolean push(Notification n, boolean manual) {
        byte[] body = n.getBody().getBytes(StandardCharsets.UTF_8);
        String timestamp = Long.toString(clock.instant().getEpochSecond());
        String nonce = crypto.randomNonce(32);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("Wechatpay-Serial", crypto.platformSerial());
        headers.put("Wechatpay-Timestamp", timestamp);
        headers.put("Wechatpay-Nonce", nonce);
        headers.put("Wechatpay-Signature", crypto.signResponse(timestamp, nonce, body));
        headers.put("Wechatpay-Signature-Type", WechatPayAuthService.SCHEMA);

        Integer status = null;
        String responseBody = null;
        String error = null;
        long started = System.nanoTime();
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(n.getNotifyUrl())).timeout(config.timeout())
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
        StringBuilder headerText = new StringBuilder("POST ").append(n.getNotifyUrl()).append('\n');
        headers.forEach((name, value) -> headerText.append(name).append(": ").append(value).append('\n'));

        NotifyAttempt attempt = new NotifyAttempt();
        attempt.setNotificationId(n.getId());
        attempt.setManual(manual);
        attempt.setRequestHeaders(headerText.toString());
        attempt.setResponseStatus(status);
        attempt.setResponseBody(responseBody);
        attempt.setError(error);
        attempt.setSuccess(success);
        attempt.setDurationMs(durationMs);
        attempt.setCreatedAt(WechatPayJson.now(clock));
        attemptMapper.insert(attempt);

        log.info("回调 {} {} -> {} {}", n.getEventType(), n.getBizNo(), n.getNotifyUrl(),
                success ? "成功" : "失败（" + (status != null ? "HTTP " + status : error) + "）");
        return success;
    }

    private void finish(long id, String status, LocalDateTime nextAttemptAt, LocalDateTime now) {
        // 手动重发可能已经把它标成 SUCCESS，那就不再改回去
        notificationMapper.finishPending(id, status, nextAttemptAt, now);
    }

    private static String abbreviate(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() > max ? text.substring(0, max) : text;
    }
}
