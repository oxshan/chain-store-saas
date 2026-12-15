package com.chainstore.product.service.impl;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import org.springframework.stereotype.Component;

/** 当前商户的库存模式（PRD R4）。单店商户固定独立库存。 */
@Component
class InventoryModeResolver {

    private final MerchantApi merchants;

    InventoryModeResolver(MerchantApi merchants) {
        this.merchants = merchants;
    }

    InventoryMode current() {
        return merchants.find(MerchantContext.require()).map(MerchantInfo::inventoryMode).orElse(InventoryMode.PER_STORE);
    }
}
