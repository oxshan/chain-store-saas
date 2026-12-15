package com.chainstore.common.storage;

import java.net.URI;
import java.time.Duration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** 用 AWS SDK v2 的预签名器对接 S3 兼容存储。预签名是本地计算，不发网络请求。 */
public class S3ObjectStorage implements ObjectStorage, AutoCloseable {

    private final S3Presigner presigner;
    private final String publicBucket;
    private final String privateBucket;

    public S3ObjectStorage(StorageProperties properties) {
        require(properties.endpoint(), "endpoint");
        require(properties.region(), "region");
        require(properties.secretKey(), "secret-key");
        this.publicBucket = require(properties.publicBucket(), "public-bucket");
        this.privateBucket = require(properties.privateBucket(), "private-bucket");
        this.presigner = S3Presigner.builder()
                .endpointOverride(URI.create(properties.endpoint()))
                .region(Region.of(properties.region()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(properties.accessKey(), properties.secretKey())))
                // 路径风格（endpoint/bucket/key）：不依赖桶名的 DNS 解析，S3 兼容服务都支持
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build();
    }

    @Override
    public PresignedUpload presignUpload(Bucket bucket, String key, String contentType, Duration ttl) {
        String url = presigner.presignPutObject(presign -> presign
                .signatureDuration(ttl)
                .putObjectRequest(put -> put.bucket(nameOf(bucket)).key(key).contentType(contentType)))
                .url().toString();
        return new PresignedUpload(key, url, contentType, (int) ttl.toSeconds());
    }

    @Override
    public String presignDownload(Bucket bucket, String key, Duration ttl) {
        return presigner.presignGetObject(presign -> presign
                .signatureDuration(ttl)
                .getObjectRequest(get -> get.bucket(nameOf(bucket)).key(key)))
                .url().toString();
    }

    @Override
    public void close() {
        presigner.close();
    }

    private String nameOf(Bucket bucket) {
        return bucket == Bucket.PUBLIC ? publicBucket : privateBucket;
    }

    private static String require(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("已配置 chainstore.storage.access-key，但缺少 chainstore.storage." + name);
        }
        return value;
    }
}
