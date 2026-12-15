package com.chainstore.order.service.impl;

import java.util.List;

record ShopPrice(List<PricingAmounts> items, PricingAmounts totals) {

    ShopPrice {
        items = List.copyOf(items);
    }
}
