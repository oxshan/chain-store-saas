package com.chainstore.common.geo.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 地图服务配置（高德 Web 服务 API 协议）。Key 为空表示不启用地图服务。
 *
 * @param amap 高德（或地图模拟服务）的地址与凭证
 */
@ConfigurationProperties("chainstore.geo")
public record GeoProperties(Amap amap) {

    public GeoProperties {
        amap = amap == null ? new Amap(null, null, null, null) : amap;
    }

    /**
     * @param baseUrl    地址：本地 / 测试指向 {@code mock-services/map}（如 http://localhost:8094），真实高德是 https://restapi.amap.com
     * @param key        Web 服务 Key；为空 = 不启用
     * @param privateKey 数字签名私钥；高德控制台开启了数字签名时必填，否则留空
     * @param timeout    连接与读取超时
     */
    public record Amap(String baseUrl, String key, String privateKey, Duration timeout) {

        public Amap {
            baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://restapi.amap.com" : baseUrl.trim();
            key = key == null || key.isBlank() ? null : key.trim();
            privateKey = privateKey == null || privateKey.isBlank() ? null : privateKey.trim();
            timeout = timeout == null ? Duration.ofSeconds(5) : timeout;
        }

        public boolean enabled() {
            return key != null;
        }
    }
}
