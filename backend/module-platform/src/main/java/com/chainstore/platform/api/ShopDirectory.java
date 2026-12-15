package com.chainstore.platform.api;

import java.util.Optional;

/**
 * 按 shopCode 查店铺。C 端接口（{@code /api/mall/v1/{shopCode}/...}）用它把路径里的 shopCode 解析成商户，
 * 再用 {@code MerchantContext.callAs(merchantId, ...)} 进入商户上下文。
 */
public interface ShopDirectory {

    /** shopCode 不存在（或已删除）时为空。停用的商户也会返回，由调用方按 {@link ShopRef#active()} 决定是否放行。 */
    Optional<ShopRef> findByShopCode(String shopCode);
}
