package com.chainstore.common.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 对象存储配置。密钥只从环境变量读，没有默认值；{@code accessKey} 为空表示不启用对象存储。
 *
 * @param endpoint      S3 兼容接口地址，例如 {@code https://s3.bitiful.net}
 * @param region        签名用的区域，例如 {@code cn-east-1}
 * @param publicBucket  公开桶
 * @param privateBucket 私有桶
 */
@ConfigurationProperties("chainstore.storage")
public record StorageProperties(
        String endpoint, String region, String accessKey, String secretKey, String publicBucket, String privateBucket) {
}
