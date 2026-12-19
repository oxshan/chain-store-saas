package com.chainstore.platform.dto;

import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.InventoryMode;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 店铺设置响应：履约方式开关、库存模式（只能设置一次）和 plat_merchant_setting 的各项配置。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantSettingRspDTO {

    private String name;
    private String shopCode;
    private BusinessMode businessMode;
    private InventoryMode inventoryMode;
    private boolean inventoryModeLocked;
    private boolean expressEnabled;
    private boolean pickupEnabled;
    private String planName;
    private LocalDateTime planExpireAt;
    /** 套餐是否已到期：到期后 C 端暂停营业，商户后台顶部提示「套餐已到期，请联系平台续期」。 */
    private boolean planExpired;
    private Integer unpaidCancelMinutes;
    private Integer autoConfirmDays;
    private Integer pointsEarnPerYuan;
    private Integer pointsPerYuan;
    private Integer pointsMaxDeductRatio;
    private Integer afterSaleDays;
    private Integer pickupOverdueDays;
    private Integer signedAutoConfirmDays;
}
