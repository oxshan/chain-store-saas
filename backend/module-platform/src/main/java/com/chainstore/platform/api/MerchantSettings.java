package com.chainstore.platform.api;

/**
 * 商户的经营设置：{@code plat_merchant_setting} 的各项配置，加上 {@code plat_merchant} 上的履约方式开关和库存模式
 * （含义见 data-model「M0」）。
 *
 * @param unpaidCancelMinutes   未支付自动取消（分钟）
 * @param autoConfirmDays       发货后自动确认收货（天）
 * @param pointsEarnPerYuan     每实付 1 元得多少积分
 * @param pointsPerYuan         多少积分抵 1 元
 * @param pointsMaxDeductRatio  积分最多抵实付的百分比
 * @param afterSaleDays         确认收货 / 核销后可申请售后的天数
 * @param pickupOverdueDays     超过取货日期多少天后标记超期未取
 * @param signedAutoConfirmDays 全部包裹签收后多少天自动确认收货
 * @param expressEnabled        是否开启快递发货
 * @param pickupEnabled         是否开启到店自提
 * @param inventoryMode         库存模式（PRD R4）
 * @param inventoryModeLocked   库存模式是否已选定；连锁商户选定前 {@code inventoryMode} 只是初值
 */
public record MerchantSettings(
        int unpaidCancelMinutes,
        int autoConfirmDays,
        int pointsEarnPerYuan,
        int pointsPerYuan,
        int pointsMaxDeductRatio,
        int afterSaleDays,
        int pickupOverdueDays,
        int signedAutoConfirmDays,
        boolean expressEnabled,
        boolean pickupEnabled,
        InventoryMode inventoryMode,
        boolean inventoryModeLocked) {
}
