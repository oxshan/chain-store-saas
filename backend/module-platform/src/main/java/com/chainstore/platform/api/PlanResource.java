package com.chainstore.platform.api;

/** 套餐限额的资源种类。 */
public enum PlanResource {
    /** 门店 + 仓库（对应 {@link PlanLimits#maxStores()}） */
    STORES,
    /** 商品（对应 {@link PlanLimits#maxProducts()}） */
    PRODUCTS
}
