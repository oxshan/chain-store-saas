package com.chainstore.product.api.dto;

/** 商品支持的履约方式（PRD R7）：仅快递 / 仅自提 / 都支持。 */
public enum FulfillmentType {
    EXPRESS_ONLY, PICKUP_ONLY, BOTH;

    public boolean supportsExpress() {
        return this != PICKUP_ONLY;
    }

    public boolean supportsPickup() {
        return this != EXPRESS_ONLY;
    }
}
