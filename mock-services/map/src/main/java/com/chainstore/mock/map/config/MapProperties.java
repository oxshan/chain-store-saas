package com.chainstore.mock.map.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 地图模拟服务配置。
 *
 * @param key              调用方的 Web 服务 Key；必填
 * @param privateKey       数字签名私钥；为空表示未开启数字签名
 * @param defaultIpAdcode  没有命中映射的公网 IP 定位到的区划
 * @param ipMappings       IP 定位映射：逗号分隔的 {@code IP 或 CIDR=adcode}
 * @param callLogRetention 调用记录最多保留的条数
 */
@ConfigurationProperties("mock-map")
public record MapProperties(String key, String privateKey, String defaultIpAdcode, String ipMappings, Integer callLogRetention) {

    public MapProperties {
        if (key == null || key.isBlank()) {
            throw new IllegalStateException("mock-map.key（环境变量 AMAP_KEY）未配置");
        }
        key = key.trim();
        privateKey = privateKey == null || privateKey.isBlank() ? null : privateKey.trim();
        defaultIpAdcode = defaultIpAdcode == null || defaultIpAdcode.isBlank() ? "310000" : defaultIpAdcode.trim();
        ipMappings = ipMappings == null ? "" : ipMappings.trim();
        callLogRetention = callLogRetention == null || callLogRetention <= 0 ? 2000 : callLogRetention;
    }

    /** 是否开启了数字签名。 */
    public boolean signatureEnabled() {
        return privateKey != null;
    }
}
