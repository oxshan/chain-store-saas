package com.chainstore.auth.internal.customer;

import com.chainstore.auth.api.AuthErrorCode;
import com.chainstore.common.error.BizException;
import com.chainstore.platform.api.ShopDirectory;
import com.chainstore.platform.api.ShopRef;
import org.springframework.stereotype.Component;

/** C 端接口进入店铺：把路径里的 shopCode 解析成商户。店铺不存在和已停用对外是同一个结果。 */
@Component
class ShopAccess {

    private final ShopDirectory shops;

    ShopAccess(ShopDirectory shops) {
        this.shops = shops;
    }

    /** @throws BizException {@code 123001} 店铺不存在或已停用 */
    ShopRef require(String shopCode) {
        return shops.findByShopCode(shopCode)
                .filter(ShopRef::active)
                .orElseThrow(() -> new BizException(AuthErrorCode.SHOP_NOT_FOUND));
    }
}
