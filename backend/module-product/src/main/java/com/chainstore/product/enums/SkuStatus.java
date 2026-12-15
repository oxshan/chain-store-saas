package com.chainstore.product.enums;

/** SKU 状态。SKU 被订单、购物车引用，不物理删除：总部去掉的 SKU 置为 DISABLED。 */
public enum SkuStatus {
    ACTIVE, DISABLED
}
