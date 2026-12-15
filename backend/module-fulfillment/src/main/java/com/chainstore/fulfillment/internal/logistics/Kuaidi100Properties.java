package com.chainstore.fulfillment.internal.logistics;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 快递 100（或物流模拟服务）的地址与凭证。凭证都来自环境变量，没有默认值，缺失时启动失败。
 *
 * @param baseUrl      服务地址。物流模拟服务如 {@code http://localhost:8093}；真实快递 100 是 {@code https://poll.kuaidi100.com}
 * @param customer     授权信息 customer（实时查询参与签名）
 * @param key          授权 key（实时查询参与签名；订阅时放在请求里）
 * @param callbackUrl  订阅时提交的回调地址：本系统的 {@code /api/callback/v1/logistics/kuaidi100}，物流服务必须能访问到
 * @param callbackSalt 订阅时提交的签名随机串，推送回调用它验签（MD5(param + salt)）；至少 16 字节
 * @param timeout      连接与读取超时，默认 5 秒
 */
@ConfigurationProperties("chainstore.logistics.kuaidi100")
public record Kuaidi100Properties(String baseUrl, String customer, String key, String callbackUrl, String callbackSalt,
        Duration timeout) {

    private static final int MIN_SALT_BYTES = 16;

    public Kuaidi100Properties {
        baseUrl = httpUrl(baseUrl, "base-url", "KUAIDI100_URL");
        if (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        customer = required(customer, "customer", "KUAIDI100_CUSTOMER");
        key = required(key, "key", "KUAIDI100_KEY");
        callbackUrl = httpUrl(callbackUrl, "callback-url", "LOGISTICS_CALLBACK_URL");
        if (callbackSalt == null || callbackSalt.getBytes(StandardCharsets.UTF_8).length < MIN_SALT_BYTES) {
            throw new IllegalStateException("chainstore.logistics.kuaidi100.callback-salt（环境变量 LOGISTICS_CALLBACK_SALT）未配置或不足 "
                    + MIN_SALT_BYTES + " 字节");
        }
        timeout = timeout == null ? Duration.ofSeconds(5) : timeout;
    }

    private static String required(String value, String name, String env) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("chainstore.logistics.kuaidi100." + name + "（环境变量 " + env + "）未配置");
        }
        return value.trim();
    }

    private static String httpUrl(String value, String name, String env) {
        String url = required(value, name, env);
        try {
            URI uri = URI.create(url);
            if (uri.getHost() != null && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
                return url;
            }
        } catch (IllegalArgumentException e) {
            // 走到下面统一报错
        }
        throw new IllegalStateException("chainstore.logistics.kuaidi100." + name + "（环境变量 " + env + "）不是合法的 http(s) 地址");
    }
}
