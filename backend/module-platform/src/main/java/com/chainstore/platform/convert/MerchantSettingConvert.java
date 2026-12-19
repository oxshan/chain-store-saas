package com.chainstore.platform.convert;

import com.chainstore.platform.api.MerchantSettings;
import com.chainstore.platform.dto.MerchantSettingRspDTO;
import com.chainstore.platform.dto.MerchantSettingUpdateReqDTO;
import com.chainstore.platform.model.Merchant;
import com.chainstore.platform.model.MerchantSetting;
import com.chainstore.platform.model.Plan;

/** 商户配置实体、跨模块 API 对象与控制器 DTO 转换。 */
public final class MerchantSettingConvert {

    private MerchantSettingConvert() {
    }

    /** data-model「M0」plat_merchant_setting 的默认值。 */
    public static MerchantSetting defaultSetting(long merchantId) {
        MerchantSetting setting = new MerchantSetting();
        setting.setMerchantId(merchantId);
        setting.setUnpaidCancelMinutes(15);
        setting.setAutoConfirmDays(7);
        setting.setPointsEarnPerYuan(1);
        setting.setPointsPerYuan(100);
        setting.setPointsMaxDeductRatio(50);
        setting.setAfterSaleDays(7);
        setting.setPickupOverdueDays(0);
        setting.setSignedAutoConfirmDays(3);
        return setting;
    }

    public static MerchantSettings toApiSettings(Merchant merchant, MerchantSetting setting) {
        return new MerchantSettings(
                setting.getUnpaidCancelMinutes(),
                setting.getAutoConfirmDays(),
                setting.getPointsEarnPerYuan(),
                setting.getPointsPerYuan(),
                setting.getPointsMaxDeductRatio(),
                setting.getAfterSaleDays(),
                setting.getPickupOverdueDays(),
                setting.getSignedAutoConfirmDays(),
                Boolean.TRUE.equals(merchant.getExpressEnabled()),
                Boolean.TRUE.equals(merchant.getPickupEnabled()),
                merchant.getInventoryMode(),
                Boolean.TRUE.equals(merchant.getInventoryModeLocked()));
    }

    public static MerchantSettingRspDTO toRsp(
            Merchant merchant,
            MerchantSetting setting,
            Plan plan,
            boolean planExpired) {
        return MerchantSettingRspDTO.builder()
                .name(merchant.getName())
                .shopCode(merchant.getShopCode())
                .businessMode(merchant.getBusinessMode())
                .inventoryMode(merchant.getInventoryMode())
                .inventoryModeLocked(Boolean.TRUE.equals(merchant.getInventoryModeLocked()))
                .expressEnabled(Boolean.TRUE.equals(merchant.getExpressEnabled()))
                .pickupEnabled(Boolean.TRUE.equals(merchant.getPickupEnabled()))
                .planName(plan == null ? null : plan.getName())
                .planExpireAt(merchant.getPlanExpireAt())
                .planExpired(planExpired)
                .unpaidCancelMinutes(setting.getUnpaidCancelMinutes())
                .autoConfirmDays(setting.getAutoConfirmDays())
                .pointsEarnPerYuan(setting.getPointsEarnPerYuan())
                .pointsPerYuan(setting.getPointsPerYuan())
                .pointsMaxDeductRatio(setting.getPointsMaxDeductRatio())
                .afterSaleDays(setting.getAfterSaleDays())
                .pickupOverdueDays(setting.getPickupOverdueDays())
                .signedAutoConfirmDays(setting.getSignedAutoConfirmDays())
                .build();
    }

    public static void applyUpdateReq(MerchantSetting setting, MerchantSettingUpdateReqDTO request) {
        setting.setUnpaidCancelMinutes(request.getUnpaidCancelMinutes());
        setting.setAutoConfirmDays(request.getAutoConfirmDays());
        setting.setPointsEarnPerYuan(request.getPointsEarnPerYuan());
        setting.setPointsPerYuan(request.getPointsPerYuan());
        setting.setPointsMaxDeductRatio(request.getPointsMaxDeductRatio());
        setting.setAfterSaleDays(request.getAfterSaleDays());
        setting.setPickupOverdueDays(request.getPickupOverdueDays());
        setting.setSignedAutoConfirmDays(request.getSignedAutoConfirmDays());
    }
}
