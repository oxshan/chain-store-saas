package com.chainstore.product.service.impl;

import com.chainstore.fulfillment.api.FreightTemplateUsageChecker;
import com.chainstore.product.mapper.ProductMapper;
import org.springframework.stereotype.Service;

/**
 * 运费模板被多少个商品使用（F7 删除模板前检查，提示「被 {0} 个商品使用」）。按<b>总部商品</b>计数：
 * 总部商品和它的门店副本只算 1 个，不会因为副本多而偏大；副本还引用而总部商品已改绑时也计入，保证引用中的模板删不掉。
 */
@Service
public class ProductFreightTemplateUsageChecker implements FreightTemplateUsageChecker {

    private final ProductMapper products;

    public ProductFreightTemplateUsageChecker(ProductMapper products) {
        this.products = products;
    }

    @Override
    public long countUsages(long templateId) {
        return products.countHqUsingFreightTemplate(templateId);
    }
}
