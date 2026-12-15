package com.chainstore.platform.internal;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.platform.api.ShopDirectory;
import com.chainstore.platform.api.ShopRef;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
class ShopDirectoryImpl implements ShopDirectory {

    private final MerchantMapper merchants;
    private final MerchantDirectory directory;

    ShopDirectoryImpl(MerchantMapper merchants, MerchantDirectory directory) {
        this.merchants = merchants;
        this.directory = directory;
    }

    /** {@code active} = 状态正常且套餐未到期：停用和套餐到期的店铺 C 端都显示"暂停营业"。 */
    @Override
    public Optional<ShopRef> findByShopCode(String shopCode) {
        if (shopCode == null || !MerchantDirectory.SHOP_CODE.matcher(shopCode).matches()) {
            return Optional.empty();
        }
        Merchant merchant = merchants.selectOne(Wrappers.<Merchant>lambdaQuery().eq(Merchant::getShopCode, shopCode));
        if (merchant == null) {
            return Optional.empty();
        }
        return Optional.of(new ShopRef(merchant.getId(), merchant.getShopCode(), merchant.getName(), directory.isAvailable(merchant)));
    }
}
