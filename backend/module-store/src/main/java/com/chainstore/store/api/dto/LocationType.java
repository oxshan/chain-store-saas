package com.chainstore.store.api.dto;

/** 库存点类型（data-model M2 {@code store_location.type}）。第一期仓库只用作共享库存模式的总部仓，不对顾客开放。 */
public enum LocationType {
    STORE, WAREHOUSE
}
