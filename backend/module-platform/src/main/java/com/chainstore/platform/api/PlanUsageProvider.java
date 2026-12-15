package com.chainstore.platform.api;

/**
 * 某种套餐资源的当前用量，平台后台的商户详情用。由拥有这种资源的模块实现（门店模块 → STORES，商品模块 → PRODUCTS）。
 * 还没有实现的资源，用量显示为未知。
 */
public interface PlanUsageProvider {

    PlanResource resource();

    /** <b>当前商户上下文</b>里这种资源的数量（含已停用的）。 */
    int currentUsage();
}
