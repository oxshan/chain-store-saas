package com.chainstore.order.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.storage.ObjectStorage;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.convert.CartConvert;
import com.chainstore.order.dto.CartAddReqDTO;
import com.chainstore.order.dto.CartItemRspDTO;
import com.chainstore.order.dto.CartRspDTO;
import com.chainstore.order.dto.CartSelectionReqDTO;
import com.chainstore.order.dto.CartUpdateReqDTO;
import com.chainstore.order.enums.CartInvalidReason;
import com.chainstore.order.mapper.CartItemMapper;
import com.chainstore.order.model.CartItem;
import com.chainstore.order.service.CartService;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.api.ShopDirectory;
import com.chainstore.platform.api.ShopRef;
import com.chainstore.product.api.SellableSkuApi;
import com.chainstore.product.api.dto.SellableSku;
import com.chainstore.store.api.StoreLocationApi;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.LongFunction;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CartServiceImpl implements CartService {

    private final ShopDirectory shops;
    private final StoreLocationApi stores;
    private final SellableSkuApi skus;
    private final StockApi stocks;
    private final CartItemMapper carts;
    private final ObjectProvider<ObjectStorage> storage;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public CartRspDTO get(String shopCode, long customerId, long storeId) {
        return inStore(shopCode, storeId, locationId ->
                CartConvert.summarize(storeId, resolve(carts.listByCustomer(customerId), storeId, locationId)));
    }

    @Override
    @Transactional
    public CartRspDTO add(String shopCode, long customerId, CartAddReqDTO request) {
        long storeId = request.getStoreId();
        return inStore(shopCode, storeId, locationId -> {
            long hqSkuId = request.getHqSkuId();
            SellableSku sku = skus.resolve(List.of(hqSkuId), storeId).get(hqSkuId);
            if (sku == null || !sku.getOnSale()) {
                throw new BizException(OrderErrorCode.PRODUCT_UNAVAILABLE);
            }
            CartItem added = CartConvert.toItem(customerId, sku, request);
            carts.addOrIncrement(added);
            List<CartItem> items = carts.listByCustomer(customerId);
            CartItem merged = items.stream()
                    .filter(item -> item.getHqSkuId() == hqSkuId && item.getOptionsHash().equals(added.getOptionsHash()))
                    .findFirst().orElseThrow(() -> new BizException(OrderErrorCode.CART_ITEM_NOT_FOUND));
            if (merged.getQty() > CartAddReqDTO.MAX_QTY) {
                throw new BizException(OrderErrorCode.INVALID_QUANTITY);
            }
            List<CartItemRspDTO> resolved = resolve(items, storeId, locationId);
            checkQuantity(resolved, merged.getId());
            return CartConvert.summarize(storeId, resolved);
        });
    }

    @Override
    @Transactional
    public CartRspDTO update(String shopCode, long customerId, long id, CartUpdateReqDTO request) {
        long storeId = request.getStoreId();
        return inStore(shopCode, storeId, locationId -> {
            if (carts.updateItem(customerId, id, request.getQty(), request.getSelected(), now()) == 0) {
                throw new BizException(OrderErrorCode.CART_ITEM_NOT_FOUND);
            }
            List<CartItemRspDTO> items = resolve(carts.listByCustomer(customerId), storeId, locationId);
            if (request.getQty() != null) {
                checkQuantity(items, id);
            }
            return CartConvert.summarize(storeId, items);
        });
    }

    @Override
    @Transactional
    public CartRspDTO select(String shopCode, long customerId, CartSelectionReqDTO request) {
        long storeId = request.getStoreId();
        return inStore(shopCode, storeId, locationId -> {
            List<CartItemRspDTO> items = resolve(carts.listByCustomer(customerId), storeId, locationId);
            List<CartItemRspDTO> valid = items.stream().filter(item -> item.getInvalidReason() == null).toList();
            if (!valid.isEmpty()) {
                carts.selectItems(customerId, valid.stream().map(CartItemRspDTO::getId).toList(), request.getSelected(), now());
                valid.forEach(item -> item.setSelected(request.getSelected()));
            }
            return CartConvert.summarize(storeId, items);
        });
    }

    @Override
    @Transactional
    public CartRspDTO delete(String shopCode, long customerId, long id, long storeId) {
        return inStore(shopCode, storeId, locationId -> {
            if (carts.deleteItems(customerId, List.of(id)) == 0) {
                throw new BizException(OrderErrorCode.CART_ITEM_NOT_FOUND);
            }
            return CartConvert.summarize(storeId, resolve(carts.listByCustomer(customerId), storeId, locationId));
        });
    }

    @Override
    @Transactional
    public CartRspDTO clearInvalid(String shopCode, long customerId, long storeId) {
        return inStore(shopCode, storeId, locationId -> {
            List<CartItemRspDTO> items = resolve(carts.listByCustomer(customerId), storeId, locationId);
            List<Long> invalid = items.stream().filter(item -> item.getInvalidReason() != null)
                    .map(CartItemRspDTO::getId).toList();
            if (!invalid.isEmpty()) {
                carts.deleteItems(customerId, invalid);
            }
            return CartConvert.summarize(storeId, items.stream().filter(item -> item.getInvalidReason() == null).toList());
        });
    }

    private CartRspDTO inStore(String shopCode, long storeId, LongFunction<CartRspDTO> action) {
        ShopRef shop = shops.findByShopCode(shopCode)
                .orElseThrow(() -> new BizException(PlatformErrorCode.SHOP_NOT_FOUND));
        if (!shop.active()) {
            throw new BizException(PlatformErrorCode.MERCHANT_SUSPENDED);
        }
        return MerchantContext.callAs(shop.merchantId(), () -> action.apply(stores.stockLocation(storeId).getId()));
    }

    private List<CartItemRspDTO> resolve(List<CartItem> items, long storeId, long locationId) {
        if (items.isEmpty()) {
            return List.of();
        }
        List<Long> hqSkuIds = items.stream().map(CartItem::getHqSkuId).distinct().toList();
        Map<Long, SellableSku> resolved = skus.resolve(hqSkuIds, storeId);
        Map<Long, Integer> available = stocks.available(locationId,
                resolved.values().stream().map(SellableSku::getSkuId).toList());
        return items.stream().map(item -> {
            SellableSku sku = resolved.get(item.getHqSkuId());
            int stock = sku == null ? 0 : available.getOrDefault(sku.getSkuId(), 0);
            return CartConvert.toResponse(item, sku, stock, sku == null ? null : imageUrl(sku.getImageKey()));
        }).toList();
    }

    private void checkQuantity(List<CartItemRspDTO> items, long id) {
        CartItemRspDTO item = items.stream().filter(row -> row.getId() == id).findFirst()
                .orElseThrow(() -> new BizException(OrderErrorCode.CART_ITEM_NOT_FOUND));
        if (item.getInvalidReason() != null && item.getInvalidReason() != CartInvalidReason.OUT_OF_STOCK) {
            throw new BizException(OrderErrorCode.PRODUCT_UNAVAILABLE);
        }
        if (item.getQty() > item.getAvailableStock()) {
            throw new BizException(OrderErrorCode.STOCK_NOT_ENOUGH);
        }
    }

    private String imageUrl(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        if (key.startsWith("https://") || key.startsWith("http://")) {
            return key;
        }
        long merchantId = MerchantContext.require();
        if (!key.startsWith("product/" + merchantId + "/") && !key.startsWith("merchants/" + merchantId + "/")
                && !key.startsWith("public/merchants/" + merchantId + "/")) {
            return null;
        }
        ObjectStorage client = storage.getIfAvailable();
        return client == null ? null : client.presignDownload(ObjectStorage.Bucket.PUBLIC, key, Duration.ofHours(12));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
