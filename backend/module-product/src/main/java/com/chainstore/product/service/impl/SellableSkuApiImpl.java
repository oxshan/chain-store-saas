package com.chainstore.product.service.impl;

import com.chainstore.product.api.SellableSkuApi;
import com.chainstore.product.api.dto.SellableSku;
import com.chainstore.product.bo.SellableSkuBO;
import com.chainstore.product.convert.SellableProductConvert;
import com.chainstore.product.service.CatalogReadService;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class SellableSkuApiImpl implements SellableSkuApi {

    private final CatalogReadService catalog;

    public SellableSkuApiImpl(CatalogReadService catalog) {
        this.catalog = catalog;
    }

    @Override
    public Map<Long, SellableSku> resolve(Collection<Long> hqSkuIds, long storeId) {
        Map<Long, SellableSku> result = new LinkedHashMap<>();
        for (SellableSkuBO bo : catalog.resolveSkus(hqSkuIds, storeId)) {
            result.put(bo.getSku().hqSkuId(), SellableProductConvert.toSellableSku(bo));
        }
        return result;
    }
}
