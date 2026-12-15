package com.chainstore.auth.internal.customer;

import com.chainstore.common.error.BizException;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.api.ShopDirectory;
import com.chainstore.platform.api.ShopRef;
import org.springframework.stereotype.Component;

/** C 端接口进入店铺：把路径里的 shopCode 解析成商户，只放行营业中的店铺。 */
@Component
class ShopAccess {

    private final ShopDirectory shops;

    ShopAccess(ShopDirectory shops) {
        this.shops = shops;
    }

    /**
     * @throws BizException {@code 113001} 店铺不存在；{@code 111001} 店铺暂停营业（已停用）
     */
    ShopRef require(String shopCode) {
        ShopRef shop = shops.findByShopCode(shopCode)
                .orElseThrow(() -> new BizException(PlatformErrorCode.SHOP_NOT_FOUND));
        if (!shop.active()) {
            throw new BizException(PlatformErrorCode.MERCHANT_SUSPENDED);
        }
        return shop;
    }
}
