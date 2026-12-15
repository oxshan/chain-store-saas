package com.chainstore.mall.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.storage.ObjectStorage;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.mall.api.MallErrorCode;
import com.chainstore.mall.convert.MallConvert;
import com.chainstore.mall.dto.DecorationImageUploadReqDTO;
import com.chainstore.mall.dto.DecorationImageUploadRspDTO;
import com.chainstore.mall.dto.HomeConfigRspDTO;
import com.chainstore.mall.dto.HomeConfigSaveReqDTO;
import com.chainstore.mall.mapper.HomeConfigMapper;
import com.chainstore.mall.model.HomeConfig;
import com.chainstore.mall.service.DecorationService;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** 商户后台店铺首页装修服务实现。 */
@Service
public class DecorationServiceImpl implements DecorationService {

    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;
    private static final Duration UPLOAD_TTL = Duration.ofMinutes(15);
    private static final Map<String, String> ALLOWED_CONTENT_TYPES = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/webp", "webp");

    private final HomeConfigMapper homeConfigMapper;
    private final JsonMapper json;
    private final Clock clock;
    private final ObjectProvider<ObjectStorage> objectStorageProvider;

    public DecorationServiceImpl(
            HomeConfigMapper homeConfigMapper,
            JsonMapper json,
            Clock clock,
            ObjectProvider<ObjectStorage> objectStorageProvider) {
        this.homeConfigMapper = homeConfigMapper;
        this.json = json;
        this.clock = clock;
        this.objectStorageProvider = objectStorageProvider;
    }

    @Override
    public HomeConfigRspDTO getHomeConfig() {
        HomeConfig config = homeConfigMapper.selectCurrent();
        return MallConvert.toHomeConfigRsp(config, json);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public HomeConfigRspDTO saveAndPublishHomeConfig(HomeConfigSaveReqDTO request) {
        long merchantId = MerchantContext.require();
        HomeConfigSaveReqDTO normalized = DecorationValidator.validateAndNormalize(merchantId, request);
        LocalDateTime now = LocalDateTime.now(clock);

        String bannersJson = json.writeValueAsString(normalized.getBanners());
        String categoriesJson = json.writeValueAsString(normalized.getCategoryEntries());
        String groupsJson = json.writeValueAsString(normalized.getProductGroups());

        HomeConfig existing = homeConfigMapper.selectCurrent();
        if (existing != null) {
            applyConfig(existing, bannersJson, categoriesJson, normalized.getNotice(), groupsJson, now);
            homeConfigMapper.updateById(existing);
            return MallConvert.toHomeConfigRsp(existing, json);
        }

        HomeConfig created = new HomeConfig();
        applyConfig(created, bannersJson, categoriesJson, normalized.getNotice(), groupsJson, now);
        try {
            homeConfigMapper.insert(created);
            return MallConvert.toHomeConfigRsp(created, json);
        } catch (DuplicateKeyException e) {
            HomeConfig winner = homeConfigMapper.selectCurrent();
            if (winner == null) {
                throw e;
            }
            applyConfig(winner, bannersJson, categoriesJson, normalized.getNotice(), groupsJson, now);
            homeConfigMapper.updateById(winner);
            return MallConvert.toHomeConfigRsp(winner, json);
        }
    }

    @Override
    public DecorationImageUploadRspDTO presignImageUpload(DecorationImageUploadReqDTO request) {
        long merchantId = MerchantContext.require();
        String contentType = request.getContentType().trim().toLowerCase(Locale.ROOT);
        String ext = ALLOWED_CONTENT_TYPES.get(contentType);
        if (ext == null) {
            throw new BizException(MallErrorCode.IMAGE_TYPE_INVALID);
        }
        if (request.getContentLength() > MAX_IMAGE_BYTES) {
            throw new BizException(MallErrorCode.IMAGE_SIZE_INVALID);
        }
        ObjectStorage storage = objectStorageProvider.getIfAvailable();
        if (storage == null) {
            throw new BizException(MallErrorCode.STORAGE_UNAVAILABLE);
        }
        String key = "merchants/" + merchantId + "/decoration/" + UUID.randomUUID().toString().replace("-", "") + "." + ext;
        ObjectStorage.PresignedUpload upload = storage.presignUpload(
                ObjectStorage.Bucket.PUBLIC, key, contentType, request.getContentLength(), UPLOAD_TTL);
        return DecorationImageUploadRspDTO.builder()
                .key(upload.key())
                .url(upload.url())
                .contentType(upload.contentType())
                .contentLength(upload.contentLength())
                .expiresInSeconds(upload.expiresInSeconds())
                .build();
    }

    private static void applyConfig(
            HomeConfig target,
            String bannersJson,
            String categoriesJson,
            String notice,
            String groupsJson,
            LocalDateTime publishedAt) {
        target.setBanners(bannersJson);
        target.setCategoryEntries(categoriesJson);
        target.setNotice(notice);
        target.setProductGroups(groupsJson);
        target.setPublishedAt(publishedAt);
    }
}
