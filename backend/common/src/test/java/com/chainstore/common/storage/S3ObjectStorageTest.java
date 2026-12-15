package com.chainstore.common.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.storage.ObjectStorage.Bucket;
import com.chainstore.common.storage.ObjectStorage.PresignedUpload;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** 预签名是本地计算，不需要真实的对象存储。 */
class S3ObjectStorageTest {

    private static StorageProperties properties(String privateBucket) {
        return new StorageProperties("https://s3.bitiful.net", "cn-east-1", "ak-test", "sk-test-secret", "shop-public", privateBucket);
    }

    @Test
    void uploadUrlTargetsTheChosenBucketAndSignsTheContentType() {
        try (S3ObjectStorage storage = new S3ObjectStorage(properties("shop-private"))) {
            PresignedUpload upload = storage.presignUpload(Bucket.PRIVATE, "license/202612/abc.jpg", "image/jpeg", 204_800, Duration.ofMinutes(10));

            assertThat(upload.key()).isEqualTo("license/202612/abc.jpg");
            assertThat(upload.contentType()).isEqualTo("image/jpeg");
            assertThat(upload.contentLength()).isEqualTo(204_800);
            assertThat(upload.expiresInSeconds()).isEqualTo(600);
            assertThat(upload.url())
                    .startsWith("https://s3.bitiful.net/shop-private/license/202612/abc.jpg?")
                    .contains("X-Amz-Expires=600", "X-Amz-Credential=ak-test", "X-Amz-Signature=")
                    // Content-Type 和 Content-Length 都在签名的头里：换类型、换大小上传会被拒绝
                    .contains("X-Amz-SignedHeaders=content-length%3Bcontent-type%3Bhost")
                    .doesNotContain("sk-test-secret");

            assertThat(storage.presignUpload(Bucket.PUBLIC, "product/1.png", "image/png", 1, Duration.ofMinutes(5)).url())
                    .startsWith("https://s3.bitiful.net/shop-public/product/1.png?");
        }
    }

    @Test
    void declaredSizeIsPartOfTheSignature() {
        try (S3ObjectStorage storage = new S3ObjectStorage(properties("shop-private"))) {
            String small = storage.presignUpload(Bucket.PRIVATE, "license/a.jpg", "image/jpeg", 1_000, Duration.ofMinutes(10)).url();
            String large = storage.presignUpload(Bucket.PRIVATE, "license/a.jpg", "image/jpeg", 1_001, Duration.ofMinutes(10)).url();

            // 同一个 key、同一个类型，只是大小差 1 字节，签名就不同：拿 1000 字节的地址传不了别的大小
            assertThat(signatureOf(small)).isNotEqualTo(signatureOf(large));
        }
    }

    @Test
    void uploadSizeMustBePositive() {
        try (S3ObjectStorage storage = new S3ObjectStorage(properties("shop-private"))) {
            for (long size : new long[] {0, -1}) {
                assertThatThrownBy(() -> storage.presignUpload(Bucket.PRIVATE, "license/a.jpg", "image/jpeg", size, Duration.ofMinutes(10)))
                        .isInstanceOf(IllegalArgumentException.class);
            }
        }
    }

    @Test
    void downloadUrlIsTemporary() {
        try (S3ObjectStorage storage = new S3ObjectStorage(properties("shop-private"))) {
            String url = storage.presignDownload(Bucket.PRIVATE, "license/202612/abc.jpg", Duration.ofMinutes(15));

            assertThat(url).startsWith("https://s3.bitiful.net/shop-private/license/202612/abc.jpg?")
                    .contains("X-Amz-Expires=900", "X-Amz-Signature=");
        }
    }

    @Test
    void differentKeysGetDifferentSignatures() {
        try (S3ObjectStorage storage = new S3ObjectStorage(properties("shop-private"))) {
            String a = storage.presignDownload(Bucket.PRIVATE, "license/a.jpg", Duration.ofMinutes(15));
            String b = storage.presignDownload(Bucket.PRIVATE, "license/b.jpg", Duration.ofMinutes(15));

            assertThat(signatureOf(a)).isNotEqualTo(signatureOf(b));
        }
    }

    @Test
    void missingBucketFailsFastAtStartup() {
        assertThatThrownBy(() -> new S3ObjectStorage(properties(" ")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("chainstore.storage.private-bucket");
    }

    private static String signatureOf(String url) {
        return url.substring(url.indexOf("X-Amz-Signature=") + "X-Amz-Signature=".length());
    }
}
