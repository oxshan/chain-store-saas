package com.chainstore.platform.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.storage.ObjectStorage;
import com.chainstore.common.storage.ObjectStorage.PresignedUpload;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.platform.api.InventoryModeLocked;
import com.chainstore.platform.api.InventoryModeLockedListener;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.api.ShopSetupFreightProvider;
import com.chainstore.platform.api.ShopSetupStoreProvider;
import com.chainstore.platform.api.ShopSetupStoreSnapshot;
import com.chainstore.platform.convert.ShopSetupConvert;
import com.chainstore.platform.dto.ShopSetupBusinessInfoReqDTO;
import com.chainstore.platform.dto.ShopSetupFulfillmentReqDTO;
import com.chainstore.platform.dto.ShopSetupInventoryModeReqDTO;
import com.chainstore.platform.dto.ShopSetupLogoUploadReqDTO;
import com.chainstore.platform.dto.ShopSetupLogoUploadRspDTO;
import com.chainstore.platform.dto.ShopSetupProgressRspDTO;
import com.chainstore.platform.internal.Merchant;
import com.chainstore.platform.mapper.ShopSetupMerchantMapper;
import com.chainstore.platform.service.ShopSetupService;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 开店初始化引导实现。
 *
 * <p>跨模块协作通过 {@link ObjectProvider} 注入 {@link ShopSetupStoreProvider}、
 * {@link ShopSetupFreightProvider}、{@link InventoryModeLockedListener}，保持 platform 底层单向依赖。
 */
@Service
public class ShopSetupServiceImpl implements ShopSetupService {

    private static final Duration UPLOAD_TTL = Duration.ofMinutes(15);
    private static final Duration VIEW_TTL = Duration.ofHours(2);
    private static final Map<String, String> LOGO_EXTENSIONS = Map.of(
            "image/jpeg", ".jpg",
            "image/png", ".png",
            "image/webp", ".webp");

    private final ShopSetupMerchantMapper merchantMapper;
    private final ObjectProvider<ShopSetupStoreProvider> storeProvider;
    private final ObjectProvider<ShopSetupFreightProvider> freightProvider;
    private final ObjectProvider<InventoryModeLockedListener> inventoryModeLockedListeners;
    private final ObjectProvider<ObjectStorage> objectStorage;
    private final Clock clock;

    public ShopSetupServiceImpl(
            ShopSetupMerchantMapper merchantMapper,
            ObjectProvider<ShopSetupStoreProvider> storeProvider,
            ObjectProvider<ShopSetupFreightProvider> freightProvider,
            ObjectProvider<InventoryModeLockedListener> inventoryModeLockedListeners,
            ObjectProvider<ObjectStorage> objectStorage,
            Clock clock) {
        this.merchantMapper = merchantMapper;
        this.storeProvider = storeProvider;
        this.freightProvider = freightProvider;
        this.inventoryModeLockedListeners = inventoryModeLockedListeners;
        this.objectStorage = objectStorage;
        this.clock = clock;
    }

    @Override
    public ShopSetupProgressRspDTO progress() {
        long merchantId = MerchantContext.require();
        Merchant merchant = requireMerchant(merchantId);
        ShopSetupStoreProvider sp = storeProvider.getIfAvailable();
        ShopSetupStoreSnapshot storeSnapshot = sp == null ? ShopSetupStoreSnapshot.EMPTY : sp.currentSnapshot();
        ShopSetupFreightProvider fp = freightProvider.getIfAvailable();
        int freightCount = fp == null ? 0 : fp.countFreightTemplates();
        ObjectStorage storage = objectStorage.getIfAvailable();
        String logoUrl = (storage != null && merchant.getLogoKey() != null && !merchant.getLogoKey().isBlank())
                ? storage.presignDownload(ObjectStorage.Bucket.PUBLIC, merchant.getLogoKey(), VIEW_TTL)
                : null;
        return ShopSetupConvert.toProgress(merchant, logoUrl, storage != null, storeSnapshot, freightCount);
    }

    @Override
    @Transactional
    public ShopSetupProgressRspDTO updateBusinessInfo(ShopSetupBusinessInfoReqDTO request) {
        long merchantId = MerchantContext.require();
        Merchant merchant = requireMerchant(merchantId);
        String name = request.getName().trim();
        String logoKey = request.getLogoKey() == null || request.getLogoKey().isBlank()
                ? merchant.getLogoKey()
                : request.getLogoKey().trim();
        merchantMapper.updateBusinessInfo(merchantId, name, logoKey, LocalDateTime.now(clock));
        return progress();
    }

    @Override
    public ShopSetupLogoUploadRspDTO createLogoUploadUrl(ShopSetupLogoUploadReqDTO request) {
        long merchantId = MerchantContext.require();
        requireMerchant(merchantId);
        ObjectStorage storage = objectStorage.getIfAvailable();
        if (storage == null) {
            throw new BizException(PlatformErrorCode.STORAGE_UNAVAILABLE);
        }
        String contentType = request.getContentType().trim().toLowerCase(Locale.ROOT);
        String ext = LOGO_EXTENSIONS.get(contentType);
        if (ext == null) {
            throw new BizException(PlatformErrorCode.LOGO_FILE_TYPE_INVALID);
        }
        String key = "merchant/" + merchantId + "/logo/" + UUID.randomUUID() + ext;
        PresignedUpload upload = storage.presignUpload(ObjectStorage.Bucket.PUBLIC, key, contentType,
                request.getSize(), UPLOAD_TTL);
        String viewUrl = storage.presignDownload(ObjectStorage.Bucket.PUBLIC, key, VIEW_TTL);
        return ShopSetupLogoUploadRspDTO.builder()
                .key(upload.key())
                .url(upload.url())
                .contentType(upload.contentType())
                .contentLength(upload.contentLength())
                .expiresInSeconds(upload.expiresInSeconds())
                .viewUrl(viewUrl)
                .build();
    }

    @Override
    @Transactional
    public ShopSetupProgressRspDTO lockInventoryMode(ShopSetupInventoryModeReqDTO request) {
        long merchantId = MerchantContext.require();
        Merchant merchant = requireMerchant(merchantId);
        if (Boolean.TRUE.equals(merchant.getInventoryModeLocked())) {
            if (merchant.getInventoryMode() != request.getInventoryMode()) {
                throw new BizException(PlatformErrorCode.INVENTORY_MODE_LOCKED);
            }
            // 已锁定为相同模式：幂等确保下游（如总部仓）已就绪
            notifyInventoryModeLocked(merchantId, request.getInventoryMode());
            return progress();
        }
        int updated = merchantMapper.lockInventoryMode(merchantId, request.getInventoryMode(), LocalDateTime.now(clock));
        if (updated == 0) {
            throw new BizException(PlatformErrorCode.INVENTORY_MODE_LOCKED);
        }
        notifyInventoryModeLocked(merchantId, request.getInventoryMode());
        return progress();
    }

    @Override
    @Transactional
    public ShopSetupProgressRspDTO updateFulfillment(ShopSetupFulfillmentReqDTO request) {
        long merchantId = MerchantContext.require();
        requireMerchant(merchantId);
        boolean express = Boolean.TRUE.equals(request.getExpressEnabled());
        boolean pickup = Boolean.TRUE.equals(request.getPickupEnabled());
        if (!express && !pickup) {
            throw new BizException(PlatformErrorCode.FULFILLMENT_REQUIRED);
        }
        merchantMapper.updateFulfillment(merchantId, express, pickup, LocalDateTime.now(clock));
        return progress();
    }

    private Merchant requireMerchant(long merchantId) {
        Merchant merchant = merchantMapper.selectActiveById(merchantId);
        if (merchant == null) {
            throw new BizException(PlatformErrorCode.MERCHANT_NOT_FOUND);
        }
        return merchant;
    }

    private void notifyInventoryModeLocked(long merchantId, com.chainstore.platform.api.InventoryMode mode) {
        InventoryModeLocked event = new InventoryModeLocked(merchantId, mode);
        inventoryModeLockedListeners.orderedStream().forEach(listener -> listener.onInventoryModeLocked(event));
    }
}
