package com.chainstore.product.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.product.api.ProductErrorCode;
import com.chainstore.product.bo.SellableProductBO;
import com.chainstore.product.convert.CategoryConvert;
import com.chainstore.product.convert.SellableProductConvert;
import com.chainstore.product.dto.MallCategoryRspDTO;
import com.chainstore.product.dto.MallProductCardRspDTO;
import com.chainstore.product.dto.MallProductDetailRspDTO;
import com.chainstore.product.service.CatalogReadService;
import com.chainstore.product.service.CategoryService;
import com.chainstore.product.service.MallProductService;
import com.chainstore.product.service.ProductImageService;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

@Service
public class MallProductServiceImpl implements MallProductService {

    private final MerchantApi merchants;
    private final CategoryService categories;
    private final CatalogReadService catalog;
    private final ProductImageService images;

    public MallProductServiceImpl(MerchantApi merchants, CategoryService categories, CatalogReadService catalog,
            ProductImageService images) {
        this.merchants = merchants;
        this.categories = categories;
        this.catalog = catalog;
        this.images = images;
    }

    /** 按 shopCode 找到正常营业的商户，在它的商户上下文里执行。 */
    private <T> T inShop(String shopCode, Supplier<T> action) {
        long merchantId = merchants.requireOpenShop(shopCode).id();
        return MerchantContext.callAs(merchantId, action);
    }

    @Override
    public List<MallCategoryRspDTO> categories(String shopCode) {
        return inShop(shopCode, () -> CategoryConvert.toMall(categories.nodes()));
    }

    @Override
    public CursorPageResult<MallProductCardRspDTO> list(String shopCode, long locationId, Long categoryId, String cursor,
            int pageSize) {
        return inShop(shopCode, () -> {
            CursorPageResult<SellableProductBO> page = catalog.listOnSale(locationId, categoryId, cursor, pageSize);
            return new CursorPageResult<>(
                    page.list().stream().map(bo -> SellableProductConvert.toMallCard(bo, images::urlOf)).toList(),
                    page.nextCursor(), page.hasMore());
        });
    }

    @Override
    public MallProductDetailRspDTO detail(String shopCode, long locationId, long hqProductId) {
        return inShop(shopCode, () -> catalog.findOnSale(locationId, hqProductId)
                .map(bo -> SellableProductConvert.toMallDetail(bo, images::urlOf))
                .orElseThrow(() -> new BizException(ProductErrorCode.PRODUCT_NOT_FOUND)));
    }
}
