package com.chainstore.product.enums;

import java.util.Arrays;
import java.util.Optional;

/**
 * 门店可改的字段（prd_sync_policy.branch_editable_fields 与 prd_product_relation.overridden_fields 里的取值）。
 * SKU 售价在覆盖记录里按 SKU 记为 {@code sku:<hq_sku_id>:price}，策略里统一叫 {@code price}。
 */
public enum BranchField {
    PRICE("price", "售价"),
    STATUS("status", "上下架"),
    TITLE("title", "商品标题"),
    MAIN_IMAGE("main_image_key", "主图"),
    DETAIL_HTML("detail_html", "商品详情"),
    PRESALE("presale_lead_minutes", "提前预订时长");

    private final String key;
    private final String label;

    BranchField(String key, String label) {
        this.key = key;
        this.label = label;
    }

    public String key() {
        return key;
    }

    public String label() {
        return label;
    }

    public static Optional<BranchField> of(String key) {
        return Arrays.stream(values()).filter(f -> f.key.equals(key)).findFirst();
    }

    /** SKU 售价的覆盖记录。 */
    public static String skuPriceKey(long hqSkuId) {
        return "sku:" + hqSkuId + ":price";
    }

    /** 覆盖记录属于哪个策略字段：{@code sku:1:price} → price。 */
    public static String policyKeyOf(String overriddenKey) {
        return overriddenKey.startsWith("sku:") && overriddenKey.endsWith(":price") ? PRICE.key : overriddenKey;
    }
}
