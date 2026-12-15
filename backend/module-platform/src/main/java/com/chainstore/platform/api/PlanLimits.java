package com.chainstore.platform.api;

/**
 * 商户当前套餐的限额。
 *
 * @param maxStores   门店 + 仓库总数上限
 * @param maxProducts 商品数上限
 */
public record PlanLimits(int maxStores, int maxProducts) {
}
