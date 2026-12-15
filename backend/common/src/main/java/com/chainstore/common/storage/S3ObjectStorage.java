package com.chainstore.common.storage;

import java.net.URI;
import java.time.Duration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;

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
    public PresignedUpload presignUpload(Bucket bucket, String key, String contentType, long contentLength, Duration ttl) {
        if (contentLength <= 0) {
            throw new IllegalArgumentException("contentLength 必须大于 0");
        }
        PresignedPutObjectRequest presigned = presigner.presignPutObject(presign -> presign
                .signatureDuration(ttl)
                .putObjectRequest(put -> put.bucket(nameOf(bucket)).key(key).contentType(contentType).contentLength(contentLength)));
        // 大小限制靠 content-length 进签名来保证；万一 SDK 行为变了没签上，宁可启动后第一次调用就报错
        if (!presigned.signedHeaders().containsKey("content-length") || !presigned.signedHeaders().containsKey("content-type")) {
            throw new IllegalStateException("预签名没有包含 content-length / content-type，无法限制上传的大小和类型");
        }
        return new PresignedUpload(key, presigned.url().toString(), contentType, contentLength, (int) ttl.toSeconds());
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
