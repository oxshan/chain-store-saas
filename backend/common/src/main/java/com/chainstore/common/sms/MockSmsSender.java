package com.chainstore.common.sms;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 对接短信模拟服务（{@code mock-services/sms}）：{@code POST /sms/send}，AppKey + HMAC-SHA256 签名。
 *
 * <p>签名：{@code X-Signature = hex(HMAC-SHA256(appSecret, appKey + "\n" + timestamp + "\n" + nonce + "\n" + 请求体原文))}，
 * 同时带 {@code X-App-Key}、{@code X-Timestamp}（毫秒）、{@code X-Nonce}。
 */
public class MockSmsSender implements SmsSender {

    public static final String PROVIDER = "MOCK";
    private static final int MIN_SECRET_BYTES = 16;

    private final URI endpoint;
    private final String appKey;
    private final String appSecret;
    private final SmsProperties.Mock config;
    private final JsonMapper json;
    private final Clock clock;
    private final HttpClient http;

    public MockSmsSender(SmsProperties.Mock config, JsonMapper json, Clock clock) {
        if (config == null || isBlank(config.baseUrl())) {
            throw new IllegalStateException("chainstore.sms.mock.base-url 未配置");
        }
        if (isBlank(config.appKey())) {
            throw new IllegalStateException("chainstore.sms.mock.app-key 未配置");
        }
        if (config.appSecret() == null || config.appSecret().getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("chainstore.sms.mock.app-secret（环境变量 SMS_MOCK_APP_SECRET）未配置或不足 "
                    + MIN_SECRET_BYTES + " 字节");
        }
        String base = config.baseUrl().trim();
        this.endpoint = URI.create((base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + "/sms/send");
        this.appKey = config.appKey().trim();
        this.appSecret = config.appSecret();
        this.config = config;
        this.json = json;
        this.clock = clock;
        this.http = HttpClient.newBuilder().connectTimeout(config.timeout()).build();
    }

    @Override
    public String provider() {
        return PROVIDER;
    }

    @Override
    public String send(String phone, String templateCode, Map<String, String> params) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("phone", phone);
        payload.put("templateCode", templateCode);
        payload.put("params", params == null ? Map.of() : params);
        byte[] body = json.writeValueAsBytes(payload);
        String timestamp = Long.toString(clock.millis());
        String nonce = UUID.randomUUID().toString();

        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(config.timeout())
                .header("Content-Type", "application/json")
                .header("X-App-Key", appKey)
                .header("X-Timestamp", timestamp)
                .header("X-Nonce", nonce)
                .header("X-Signature", sign(appSecret, appKey, timestamp, nonce, body))
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new SmsSendException("短信模拟服务请求失败：" + e, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SmsSendException("短信模拟服务请求被中断", e);
        }
        if (response.statusCode() != 200) {
            // 响应体只进日志；不带手机号和参数
            throw new SmsSendException("短信模拟服务返回 HTTP " + response.statusCode() + "：" + abbreviate(response.body()));
        }
        try {
            JsonNode messageId = json.readTree(response.body()).get("messageId");
            if (messageId == null || !messageId.isString() || messageId.asString().isBlank()) {
                throw new SmsSendException("短信模拟服务的响应里没有 messageId");
            }
            return messageId.asString();
        } catch (JacksonException e) {
            throw new SmsSendException("短信模拟服务的响应不是合法的 JSON", e);
        }
    }

    static String sign(String secret, String appKey, String timestamp, String nonce, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((appKey + "\n" + timestamp + "\n" + nonce + "\n").getBytes(StandardCharsets.UTF_8));
            mac.update(body);
            return HexFormat.of().formatHex(mac.doFinal());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() > 200 ? text.substring(0, 200) + "…" : text;
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
