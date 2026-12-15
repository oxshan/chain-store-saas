package com.chainstore.store.api.dto;

/** 库存点状态。停用的库存点不出现在 C 端，不能下单、不能预约自提。 */
public enum LocationStatus {
    ACTIVE, DISABLED
}
