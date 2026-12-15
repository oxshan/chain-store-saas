package com.chainstore.common.storage;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.Duration;

/**
 * 对象存储（缤纷云 Bitiful，S3 兼容；tech-selection 3.4）。文件不经过后端：前端拿预签名地址直传，后端只存对象 key。
 *
 * <p>没有配置 {@code chainstore.storage.access-key} 时没有这个 Bean，用 {@code ObjectProvider<ObjectStorage>} 注入并自行处理缺失。
 */
public interface ObjectStorage {

    /** 两个桶：公开桶放商品图等可公开访问的文件，私有桶放营业执照等资质文件。 */
    enum Bucket {
        PUBLIC, PRIVATE
    }

    /**
     * 生成直传地址。前端用 {@code PUT} 上传，并且必须带上相同的 {@code Content-Type} 请求头。
     *
     * <p>文件类型和大小都参与签名：上传时 {@code Content-Type} 不同、或内容长度不是 {@code contentLength}，对象存储会拒绝。
     * 所以大小上限由调用方在签名前校验 {@code contentLength} 即可（预签名的 PUT 没有"范围"条件，只能签死长度）。
     *
     * @param key           对象 key，由后端生成，不能来自用户输入
     * @param contentType   文件类型
     * @param contentLength 文件大小（字节），必须大于 0
     */
    PresignedUpload presignUpload(Bucket bucket, String key, String contentType, long contentLength, Duration ttl);

    /** 生成临时查看地址（私有桶的文件只能这样访问）。 */
    String presignDownload(Bucket bucket, String key, Duration ttl);

    /**
     * @param key         对象 key，上传成功后提交给业务接口
     * @param url         预签名地址
     * @param contentType 上传时必须带的 Content-Type
     * @param contentLength 上传内容必须正好是这么多字节（浏览器会自动带 Content-Length）
     * @param expiresInSeconds 地址有效期（秒）
     */
    record PresignedUpload(String key, String url, String contentType,
            @JsonFormat(shape = JsonFormat.Shape.NUMBER) long contentLength, int expiresInSeconds) {
    }
}
