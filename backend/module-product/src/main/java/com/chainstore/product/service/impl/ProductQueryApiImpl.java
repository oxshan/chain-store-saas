package com.chainstore.product.service.impl;

import com.chainstore.common.web.CursorPageResult;
import com.chainstore.product.api.ProductQueryApi;
import com.chainstore.product.api.dto.CategoryNode;
import com.chainstore.product.api.dto.ProductCard;
import com.chainstore.product.api.dto.ProductDetail;
import com.chainstore.product.bo.SellableProductBO;
import com.chainstore.product.convert.SellableProductConvert;
import com.chainstore.product.service.CatalogReadService;
import com.chainstore.product.service.CategoryService;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class ProductQueryApiImpl implements ProductQueryApi {

    private final CatalogReadService catalog;
    private final CategoryService categories;

    public ProductQueryApiImpl(CatalogReadService catalog, CategoryService categories) {
        this.catalog = catalog;
        this.categories = categories;
    }

    @Override
    public CursorPageResult<ProductCard> listOnSale(long storeId, Long categoryId, String cursor, int pageSize) {
        CursorPageResult<SellableProductBO> page = catalog.listOnSale(storeId, categoryId, cursor, pageSize);
        return new CursorPageResult<>(page.list().stream().map(SellableProductConvert::toCard).toList(), page.nextCursor(),
                page.hasMore());
    }

    @Override
    public List<ProductCard> listByHqProductIds(long storeId, List<Long> hqProductIds) {
        return catalog.listOnSaleByHqIds(storeId, hqProductIds).stream().map(SellableProductConvert::toCard).toList();
    }

    @Override
    public Optional<ProductDetail> detail(long storeId, long hqProductId) {
        return catalog.findOnSale(storeId, hqProductId).map(SellableProductConvert::toDetail);
    }

    @Override
    public List<CategoryNode> categories() {
        return categories.nodes();
    }
}
