package com.chainstore.product.service.impl;

import com.chainstore.platform.api.PlanResource;
import com.chainstore.platform.api.PlanUsageProvider;
import com.chainstore.product.mapper.ProductMapper;
import org.springframework.stereotype.Service;

/** 套餐用量：商品数只统计总部商品（含下架的），不统计门店副本。 */
@Service
public class ProductPlanUsageProvider implements PlanUsageProvider {

    private final ProductMapper products;

    public ProductPlanUsageProvider(ProductMapper products) {
        this.products = products;
    }

    @Override
    public PlanResource resource() {
        return PlanResource.PRODUCTS;
    }

    @Override
    public int currentUsage() {
        return Math.toIntExact(products.countHq());
    }
}
