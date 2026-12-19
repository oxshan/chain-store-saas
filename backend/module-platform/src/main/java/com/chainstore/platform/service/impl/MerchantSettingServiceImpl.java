package com.chainstore.platform.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.platform.api.InventoryModeLocked;
import com.chainstore.platform.api.InventoryModeLockedListener;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.convert.MerchantSettingConvert;
import com.chainstore.platform.dto.MerchantSettingRspDTO;
import com.chainstore.platform.dto.MerchantSettingUpdateReqDTO;
import com.chainstore.platform.mapper.MerchantMapper;
import com.chainstore.platform.mapper.MerchantSettingMapper;
import com.chainstore.platform.mapper.PlanMapper;
import com.chainstore.platform.model.Merchant;
import com.chainstore.platform.model.MerchantSetting;
import com.chainstore.platform.model.Plan;
import com.chainstore.platform.service.MerchantDirectoryService;
import com.chainstore.platform.service.MerchantSettingService;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 商户后台的店铺设置实现。plat_merchant / plat_merchant_setting 是平台级表（多租户插件不加条件），
 * 这里一律用 {@link MerchantContext#require()}（来自 token）作为主键访问，不接受任何外部传入的商户 ID。
 */
@Service
public class MerchantSettingServiceImpl implements MerchantSettingService {

    private final MerchantMapper merchants;
    private final MerchantSettingMapper settings;
    private final MerchantDirectoryService directory;
    private final PlanMapper plans;
    private final ObjectProvider<InventoryModeLockedListener> inventoryModeLockedListeners;
    private final Clock clock;

    public MerchantSettingServiceImpl(
            MerchantMapper merchants,
            MerchantSettingMapper settings,
            MerchantDirectoryService directory,
            PlanMapper plans,
            ObjectProvider<InventoryModeLockedListener> inventoryModeLockedListeners,
            Clock clock) {
        this.merchants = merchants;
        this.settings = settings;
        this.directory = directory;
        this.plans = plans;
        this.inventoryModeLockedListeners = inventoryModeLockedListeners;
        this.clock = clock;
    }

    @Override
    public MerchantSettingRspDTO get() {
        long merchantId = MerchantContext.require();
        Merchant merchant = directory.requireById(merchantId);
        MerchantSetting setting = directory.settingOf(merchantId);
        Plan plan = merchant.getPlanId() == null ? null : plans.selectById(merchant.getPlanId());
        return MerchantSettingConvert.toRsp(merchant, setting, plan, directory.isPlanExpired(merchant));
    }

    @Override
    @Transactional
    public MerchantSettingRspDTO update(MerchantSettingUpdateReqDTO request) {
        long merchantId = MerchantContext.require();
        Merchant merchant = directory.requireById(merchantId);
        if (!request.getExpressEnabled() && !request.getPickupEnabled()) {
            throw new BizException(PlatformErrorCode.FULFILLMENT_REQUIRED);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        Long actorId = currentUserId();
        if (request.getInventoryMode() != null) {
            lockInventoryMode(merchant, request, now, actorId);
        }
        merchants.updateFulfillment(
                merchantId, request.getExpressEnabled(), request.getPickupEnabled(), now, actorId);

        MerchantSetting setting = directory.settingOf(merchantId);
        MerchantSettingConvert.applyUpdateReq(setting, request);
        settings.updateById(setting);
        return get();
    }

    /**
     * 库存模式只能设置一次：靠 {@code WHERE inventory_mode_locked = 0} 的条件更新保证，并发的两次设置只有一个成功。
     * 已锁定时再传相同的值视为没有修改。
     */
    private void lockInventoryMode(
            Merchant merchant,
            MerchantSettingUpdateReqDTO request,
            LocalDateTime now,
            Long actorId) {
        if (Boolean.TRUE.equals(merchant.getInventoryModeLocked())) {
            if (merchant.getInventoryMode() != request.getInventoryMode()) {
                throw new BizException(PlatformErrorCode.INVENTORY_MODE_LOCKED);
            }
            return;
        }
        int updated = merchants.lockInventoryMode(merchant.getId(), request.getInventoryMode(), now, actorId);
        if (updated == 0) {
            throw new BizException(PlatformErrorCode.INVENTORY_MODE_LOCKED);
        }
        InventoryModeLocked event = new InventoryModeLocked(merchant.getId(), request.getInventoryMode());
        inventoryModeLockedListeners.orderedStream().forEach(listener -> listener.onInventoryModeLocked(event));
    }

    private static Long currentUserId() {
        return LoginUser.current().map(LoginUser::userId).orElse(null);
    }
}
