package com.chainstore.platform.api;

/** 商户配置（plat_merchant_setting），含义见 data-model「M0」。 */
public record MerchantSettingInfo(
        int unpaidCancelMinutes,
        int autoConfirmDays,
        int pointsEarnPerYuan,
        int pointsPerYuan,
        int pointsMaxDeductRatio,
        int afterSaleDays,
        int pickupOverdueDays,
        int signedAutoConfirmDays) {
}
