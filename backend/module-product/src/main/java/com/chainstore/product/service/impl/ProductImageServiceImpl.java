package com.chainstore.product.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.storage.ObjectStorage;
import com.chainstore.common.storage.ObjectStorage.PresignedUpload;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.product.api.ProductErrorCode;
import com.chainstore.product.dto.FilePresignReqDTO;
import com.chainstore.product.dto.FilePresignRspDTO;
import com.chainstore.product.service.ProductImageService;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
public class ProductImageServiceImpl implements ProductImageService {

    /** 允许的图片类型 → 扩展名 */
    static final Map<String, String> IMAGE_TYPES = Map.of("image/jpeg", "jpg", "image/png", "png", "image/webp", "webp");
    /** key 格式：product/{merchantId}/{128 位随机数}.{扩展名} */
    private static final Pattern KEY = Pattern.compile("product/(\\d+)/[0-9a-f]{32}\\.(jpg|png|webp)");
    private static final Duration UPLOAD_TTL = Duration.ofMinutes(15);
    /** 查看地址有效期。public 桶也用签名地址，不依赖桶的公开读配置 */
    private static final Duration VIEW_TTL = Duration.ofHours(12);

    private final ObjectProvider<ObjectStorage> storage;
    private final SecureRandom random = new SecureRandom();

    public ProductImageServiceImpl(ObjectProvider<ObjectStorage> storage) {
        this.storage = storage;
    }

    @Override
    public FilePresignRspDTO presign(FilePresignReqDTO req) {
        String extension = IMAGE_TYPES.get(req.getContentType());
        if (extension == null) {
            throw new BizException(ProductErrorCode.IMAGE_TYPE_INVALID);
        }
        ObjectStorage objectStorage = storage.getIfAvailable();
        if (objectStorage == null) {
            throw new BizException(ProductErrorCode.STORAGE_UNAVAILABLE);
        }
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        String key = "product/" + MerchantContext.require() + "/" + HexFormat.of().formatHex(bytes) + "." + extension;
        PresignedUpload upload = objectStorage.presignUpload(ObjectStorage.Bucket.PUBLIC, key, req.getContentType(),
                req.getContentLength(), UPLOAD_TTL);
        FilePresignRspDTO dto = new FilePresignRspDTO();
        dto.setKey(upload.key());
        dto.setUrl(upload.url());
        dto.setContentType(upload.contentType());
        dto.setContentLength(upload.contentLength());
        dto.setExpiresInSeconds(upload.expiresInSeconds());
        dto.setViewUrl(objectStorage.presignDownload(ObjectStorage.Bucket.PUBLIC, key, VIEW_TTL));
        return dto;
    }

    @Override
    public void checkKeys(Collection<String> keys) {
        String merchantId = String.valueOf(MerchantContext.require());
        for (String key : keys) {
            if (key == null || key.isEmpty()) {
                continue;
            }
            Matcher matcher = KEY.matcher(key);
            if (!matcher.matches() || !matcher.group(1).equals(merchantId)) {
                throw new BizException(ProductErrorCode.IMAGE_INVALID);
            }
        }
    }

    @Override
    public String urlOf(String key) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        ObjectStorage objectStorage = storage.getIfAvailable();
        return objectStorage == null ? null : objectStorage.presignDownload(ObjectStorage.Bucket.PUBLIC, key, VIEW_TTL);
    }
}
