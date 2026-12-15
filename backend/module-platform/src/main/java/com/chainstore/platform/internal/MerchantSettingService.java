package com.chainstore.platform.internal;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.platform.api.InventoryModeLocked;
import com.chainstore.platform.api.InventoryModeLockedListener;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.internal.PlatformDtos.SettingsRequest;
import com.chainstore.platform.internal.PlatformDtos.SettingsView;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 商户后台的店铺设置。plat_merchant / plat_merchant_setting 是平台级表（多租户插件不加条件），
 * 这里一律用 {@link MerchantContext#require()}（来自 token）作为主键访问，不接受任何外部传入的商户 ID。
 */
@Service
class MerchantSettingService {

    private final MerchantMapper merchants;
    private final MerchantSettingMapper settings;
    private final MerchantDirectory directory;
    private final PlanMapper plans;
    private final ObjectProvider<InventoryModeLockedListener> inventoryModeLockedListeners;

    MerchantSettingService(MerchantMapper merchants, MerchantSettingMapper settings, MerchantDirectory directory,
            PlanMapper plans, ObjectProvider<InventoryModeLockedListener> inventoryModeLockedListeners) {
        this.merchants = merchants;
        this.settings = settings;
        this.directory = directory;
        this.plans = plans;
        this.inventoryModeLockedListeners = inventoryModeLockedListeners;
    }

    SettingsView get() {
        long merchantId = MerchantContext.require();
        Merchant m = directory.requireById(merchantId);
        MerchantSetting s = directory.settingOf(merchantId);
        Plan plan = m.getPlanId() == null ? null : plans.selectById(m.getPlanId());
        return new SettingsView(m.getName(), m.getShopCode(), m.getBusinessMode(), m.getInventoryMode(),
                Boolean.TRUE.equals(m.getInventoryModeLocked()), Boolean.TRUE.equals(m.getExpressEnabled()),
                Boolean.TRUE.equals(m.getPickupEnabled()), plan == null ? null : plan.getName(), m.getPlanExpireAt(),
                directory.isPlanExpired(m), s.getUnpaidCancelMinutes(), s.getAutoConfirmDays(),
                s.getPointsEarnPerYuan(), s.getPointsPerYuan(), s.getPointsMaxDeductRatio(), s.getAfterSaleDays(),
                s.getPickupOverdueDays(), s.getSignedAutoConfirmDays());
    }

    @Transactional
    SettingsView update(SettingsRequest request) {
        long merchantId = MerchantContext.require();
        Merchant merchant = directory.requireById(merchantId);
        if (!request.expressEnabled() && !request.pickupEnabled()) {
            throw new BizException(PlatformErrorCode.FULFILLMENT_REQUIRED);
        }
        if (request.inventoryMode() != null) {
            lockInventoryMode(merchant, request);
        }
        merchants.update(new Merchant(), Wrappers.<Merchant>lambdaUpdate()
                .set(Merchant::getExpressEnabled, request.expressEnabled())
                .set(Merchant::getPickupEnabled, request.pickupEnabled())
                .eq(Merchant::getId, merchantId));

        MerchantSetting setting = directory.settingOf(merchantId);
        setting.setUnpaidCancelMinutes(request.unpaidCancelMinutes());
        setting.setAutoConfirmDays(request.autoConfirmDays());
        setting.setPointsEarnPerYuan(request.pointsEarnPerYuan());
        setting.setPointsPerYuan(request.pointsPerYuan());
        setting.setPointsMaxDeductRatio(request.pointsMaxDeductRatio());
        setting.setAfterSaleDays(request.afterSaleDays());
        setting.setPickupOverdueDays(request.pickupOverdueDays());
        setting.setSignedAutoConfirmDays(request.signedAutoConfirmDays());
        settings.updateById(setting);
        return get();
    }

    /**
     * 库存模式只能设置一次：靠 {@code WHERE inventory_mode_locked = 0} 的条件更新保证，并发的两次设置只有一个成功。
     * 已锁定时再传相同的值视为没有修改。
     */
    private void lockInventoryMode(Merchant merchant, SettingsRequest request) {
        if (Boolean.TRUE.equals(merchant.getInventoryModeLocked())) {
            if (merchant.getInventoryMode() != request.inventoryMode()) {
                throw new BizException(PlatformErrorCode.INVENTORY_MODE_LOCKED);
            }
            return;
        }
        int updated = merchants.update(new Merchant(), Wrappers.<Merchant>lambdaUpdate()
                .set(Merchant::getInventoryMode, request.inventoryMode())
                .set(Merchant::getInventoryModeLocked, true)
                .eq(Merchant::getId, merchant.getId())
                .eq(Merchant::getInventoryModeLocked, false));
        if (updated == 0) {
            throw new BizException(PlatformErrorCode.INVENTORY_MODE_LOCKED);
        }
        InventoryModeLocked event = new InventoryModeLocked(merchant.getId(), request.inventoryMode());
        inventoryModeLockedListeners.orderedStream().forEach(listener -> listener.onInventoryModeLocked(event));
    }
}
