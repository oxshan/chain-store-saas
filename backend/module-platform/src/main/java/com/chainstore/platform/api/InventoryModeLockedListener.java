package com.chainstore.platform.api;

/**
 * 商户选定并锁定库存模式时的扩展回调（例如共享库存模式下由门店模块自动创建唯一总部仓）。
 *
 * <p>平台模块在锁定库存模式的<b>同一个事务</b>里、<b>当前商户上下文</b>中同步调用所有实现；
 * 实现必须可重入（重复调用不产生重复数据）。
 */
public interface InventoryModeLockedListener {

    void onInventoryModeLocked(InventoryModeLocked event);
}
