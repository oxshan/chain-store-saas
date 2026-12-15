package com.chainstore.platform.internal;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.platform.api.ShopDirectory;
import com.chainstore.platform.api.ShopRef;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
class ShopDirectoryImpl implements ShopDirectory {

    private static final String STATUS_ACTIVE = "ACTIVE";
    /** shop_code 是 VARCHAR(32)；格式不对的直接当不存在，不查库。 */
    private static final Pattern SHOP_CODE = Pattern.compile("^[A-Za-z0-9_-]{1,32}$");

    private final ShopEntryMapper mapper;

    ShopDirectoryImpl(ShopEntryMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<ShopRef> findByShopCode(String shopCode) {
        if (shopCode == null || !SHOP_CODE.matcher(shopCode).matches()) {
            return Optional.empty();
        }
        ShopEntry entry = mapper.selectOne(Wrappers.<ShopEntry>lambdaQuery().eq(ShopEntry::getShopCode, shopCode));
        if (entry == null) {
            return Optional.empty();
        }
        return Optional.of(new ShopRef(entry.getId(), entry.getShopCode(), entry.getName(), STATUS_ACTIVE.equals(entry.getStatus())));
    }
}
