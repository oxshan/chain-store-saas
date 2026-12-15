package com.chainstore.store.api.dto;

/** 分店的商品同步方式：AUTO = 总部更新后自动同步到副本；MANUAL = 门店确认后才同步。 */
public enum ProductSyncMode {
    AUTO, MANUAL
}
