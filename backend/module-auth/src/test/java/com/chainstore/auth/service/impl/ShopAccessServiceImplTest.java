package com.chainstore.auth.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.api.ShopRef;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ShopAccessServiceImplTest {

    private static final Map<String, ShopRef> SHOPS = Map.of(
            "open", new ShopRef(1L, "open", "营业中", true),
            "closed", new ShopRef(2L, "closed", "已停用", false));

    private final ShopAccessServiceImpl access = new ShopAccessServiceImpl(
            shopCode -> Optional.ofNullable(SHOPS.get(shopCode)));

    @Test
    void returnsAnActiveShop() {
        assertThat(access.require("open")).isEqualTo(new ShopRef(1L, "open", "营业中", true));
    }

    @Test
    void missingShopIsNotFound() {
        assertThatThrownBy(() -> access.require("missing")).isInstanceOfSatisfying(BizException.class, e -> {
            assertThat(e.errorCode()).isEqualTo(PlatformErrorCode.SHOP_NOT_FOUND);
            assertThat(e.code()).isEqualTo(113001);
        });
    }

    @Test
    void suspendedShopIsClosed() {
        assertThatThrownBy(() -> access.require("closed")).isInstanceOfSatisfying(BizException.class, e -> {
            assertThat(e.errorCode()).isEqualTo(PlatformErrorCode.MERCHANT_SUSPENDED);
            assertThat(e.code()).isEqualTo(111001);
            assertThat(e.getMessage()).isEqualTo("店铺暂停营业");
        });
    }
}
