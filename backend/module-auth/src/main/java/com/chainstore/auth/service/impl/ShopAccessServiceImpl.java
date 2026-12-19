package com.chainstore.auth.service.impl;

import com.chainstore.auth.service.ShopAccessService;
import com.chainstore.common.error.BizException;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.api.ShopDirectory;
import com.chainstore.platform.api.ShopRef;
import org.springframework.stereotype.Service;

/** C 端接口进入店铺：把路径里的 shopCode 解析成商户，只放行营业中的店铺。 */
@Service
public class ShopAccessServiceImpl implements ShopAccessService {

    private final ShopDirectory shops;

    public ShopAccessServiceImpl(ShopDirectory shops) {
        this.shops = shops;
    }

    @Override
    public ShopRef require(String shopCode) {
        ShopRef shop = shops.findByShopCode(shopCode)
                .orElseThrow(() -> new BizException(PlatformErrorCode.SHOP_NOT_FOUND));
        if (!shop.active()) {
            throw new BizException(PlatformErrorCode.MERCHANT_SUSPENDED);
        }
        return shop;
    }
}
