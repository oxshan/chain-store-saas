package com.chainstore.product.service.impl;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** 当前商户的经营模式与库存模式（PRD R4）。单店商户固定独立库存。 */
@Component
class InventoryModeResolver {

    private final MerchantApi merchants;

    InventoryModeResolver(MerchantApi merchants) {
        this.merchants = merchants;
    }

    private Optional<MerchantInfo> merchant() {
        return merchants.find(MerchantContext.require());
    }

    InventoryMode current() {
        return merchant().map(MerchantInfo::inventoryMode).orElse(InventoryMode.PER_STORE);
    }

    /** 复制模式生效（有门店副本）：独立库存模式，含单店商户。 */
    boolean copyMode() {
        return current() == InventoryMode.PER_STORE;
    }

    boolean singleStore() {
        return merchant().map(m -> m.businessMode() == BusinessMode.SINGLE).orElse(false);
    }

    /** 后台展示下发 / 同步 / 门店商品的模式：连锁 + 独立库存（PRD 4.1）。 */
    boolean chainCopyMode() {
        return merchant().map(m -> m.businessMode() == BusinessMode.CHAIN && m.inventoryMode() == InventoryMode.PER_STORE)
                .orElse(false);
    }
}
