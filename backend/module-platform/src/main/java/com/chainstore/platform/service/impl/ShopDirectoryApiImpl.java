package com.chainstore.platform.service.impl;

import com.chainstore.platform.api.ShopDirectory;
import com.chainstore.platform.api.ShopRef;
import com.chainstore.platform.service.MerchantDirectoryService;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** {@link ShopDirectory} 实现。 */
@Service
public class ShopDirectoryApiImpl implements ShopDirectory {

    private final MerchantDirectoryService directory;

    public ShopDirectoryApiImpl(MerchantDirectoryService directory) {
        this.directory = directory;
    }

    @Override
    public Optional<ShopRef> findByShopCode(String shopCode) {
        return directory.findShopRefByCode(shopCode);
    }
}
