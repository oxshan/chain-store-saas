package com.chainstore.auth.service;

import com.chainstore.platform.api.ShopRef;

/** C 端接口进入店铺：把路径里的 shopCode 解析成商户，只放行营业中的店铺。 */
public interface ShopAccessService {

    /**
     * @throws com.chainstore.common.error.BizException {@code 113001} 店铺不存在；{@code 111001} 店铺暂停营业（已停用）
     */
    ShopRef require(String shopCode);
}
