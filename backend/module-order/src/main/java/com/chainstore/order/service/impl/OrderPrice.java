package com.chainstore.order.service.impl;

import java.util.List;

record OrderPrice(List<ShopPrice> shops, PricingAmounts totals) {

    OrderPrice {
        shops = List.copyOf(shops);
    }
}
