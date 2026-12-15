package com.chainstore.product.service.impl;

import com.chainstore.common.web.CursorCodec;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.product.bo.ProductCursorBO;
import com.chainstore.product.bo.SellableProductBO;
import com.chainstore.product.bo.SellableSkuBO;
import com.chainstore.product.enums.OwnerType;
import com.chainstore.product.mapper.OptionMapper;
import com.chainstore.product.mapper.ProductMapper;
import com.chainstore.product.mapper.SkuMapper;
import com.chainstore.product.model.Option;
import com.chainstore.product.model.Product;
import com.chainstore.product.model.Sku;
import com.chainstore.product.service.CatalogReadService;
import com.chainstore.product.service.CategoryService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class CatalogReadServiceImpl implements CatalogReadService {

    static final int MAX_PAGE_SIZE = 100;
    static final int MAX_HQ_IDS = 200;

    private final ProductMapper products;
    private final SkuMapper skus;
    private final OptionMapper options;
    private final CategoryService categories;
    private final InventoryModeResolver inventoryMode;

    public CatalogReadServiceImpl(ProductMapper products, SkuMapper skus, OptionMapper options, CategoryService categories,
            InventoryModeResolver inventoryMode) {
        this.products = products;
        this.skus = skus;
        this.options = options;
        this.categories = categories;
        this.inventoryMode = inventoryMode;
    }

    /** 共享库存取总部商品（location 0），独立库存取该门店副本。 */
    private record Scope(OwnerType ownerType, long locationId) {
    }

    private Scope scope(long storeId) {
        return inventoryMode.current() == InventoryMode.SHARED ? new Scope(OwnerType.HQ, 0L) : new Scope(OwnerType.BRANCH, storeId);
    }

    @Override
    public CursorPageResult<SellableProductBO> listOnSale(long storeId, Long categoryId, String cursor, int pageSize) {
        int size = Math.clamp(pageSize, 1, MAX_PAGE_SIZE);
        Scope scope = scope(storeId);
        Set<Long> categoryIds = categoryId == null ? null : categories.selfAndChildren(categoryId);
        ProductCursorBO after = CursorCodec.decode(cursor, ProductCursorBO.class);
        List<Product> fetched = products.selectOnSalePage(scope.ownerType(), scope.locationId(), categoryIds,
                after == null ? null : after.getSort(), after == null ? null : after.getHqProductId(), size + 1);
        List<SellableProductBO> assembled = assemble(fetched);
        return CursorPageResult.of(assembled, size,
                bo -> CursorCodec.encode(new ProductCursorBO(bo.getProduct().getSort(), bo.getProduct().hqProductId())),
                Function.identity());
    }

    @Override
    public List<SellableProductBO> listOnSaleByHqIds(long storeId, List<Long> hqProductIds) {
        List<Long> ids = hqProductIds == null ? List.of()
                : new ArrayList<>(new LinkedHashSet<>(hqProductIds)).stream().limit(MAX_HQ_IDS).toList();
        if (ids.isEmpty()) {
            return List.of();
        }
        Scope scope = scope(storeId);
        Map<Long, SellableProductBO> byHqId = assemble(products.selectByHqIds(scope.ownerType(), scope.locationId(), ids)).stream()
                .filter(SellableProductBO::onSale)
                .collect(Collectors.toMap(bo -> bo.getProduct().hqProductId(), Function.identity(), (a, b) -> a));
        return ids.stream().map(byHqId::get).filter(bo -> bo != null).toList();
    }

    @Override
    public Optional<SellableProductBO> findOnSale(long storeId, long hqProductId) {
        return listOnSaleByHqIds(storeId, List.of(hqProductId)).stream().findFirst();
    }

    @Override
    public List<SellableSkuBO> resolveSkus(Collection<Long> hqSkuIds, long storeId) {
        if (hqSkuIds == null || hqSkuIds.isEmpty()) {
            return List.of();
        }
        Scope scope = scope(storeId);
        List<Sku> resolved = skus.selectByHqSkuIds(scope.ownerType(), scope.locationId(), new LinkedHashSet<>(hqSkuIds));
        if (resolved.isEmpty()) {
            return List.of();
        }
        Set<Long> productIds = resolved.stream().map(Sku::getProductId).collect(Collectors.toSet());
        Map<Long, SellableProductBO> byProductId = assemble(products.selectByIds(productIds)).stream()
                .collect(Collectors.toMap(bo -> bo.getProduct().getId(), Function.identity()));
        List<SellableSkuBO> result = new ArrayList<>();
        for (Sku sku : resolved) {
            SellableProductBO bo = byProductId.get(sku.getProductId());
            if (bo != null) {
                result.add(new SellableSkuBO(sku, bo));
            }
        }
        return result;
    }

    /** 补齐 SKU、加购项和总部商品；副本的总部商品已不存在时丢弃。保持入参顺序。 */
    private List<SellableProductBO> assemble(List<Product> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        List<Long> ids = list.stream().map(Product::getId).toList();
        Map<Long, List<Sku>> skusByProduct = skus.selectByProductIds(ids).stream().collect(Collectors.groupingBy(Sku::getProductId));
        Map<Long, List<Option>> optionsByProduct = options.selectByProductIds(ids).stream()
                .collect(Collectors.groupingBy(Option::getProductId));
        Set<Long> hqIds = list.stream().filter(p -> p.getOwnerType() == OwnerType.BRANCH).map(Product::getSourceProductId)
                .collect(Collectors.toSet());
        Map<Long, Product> hqById = hqIds.isEmpty() ? Map.of()
                : products.selectByIds(hqIds).stream().collect(Collectors.toMap(Product::getId, Function.identity()));
        List<SellableProductBO> result = new ArrayList<>();
        for (Product p : list) {
            Product hq = p.getOwnerType() == OwnerType.HQ ? p : hqById.get(p.getSourceProductId());
            if (hq == null) {
                continue;
            }
            result.add(SellableProductBO.builder()
                    .product(p)
                    .hq(hq)
                    .skus(skusByProduct.getOrDefault(p.getId(), List.of()))
                    .options(optionsByProduct.getOrDefault(p.getId(), List.of()))
                    .build());
        }
        return result;
    }
}
