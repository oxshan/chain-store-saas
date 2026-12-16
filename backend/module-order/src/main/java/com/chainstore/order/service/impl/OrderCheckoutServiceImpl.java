package com.chainstore.order.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.CartOptionBO;
import com.chainstore.order.bo.CheckoutBO;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.convert.CartOptionConvert;
import com.chainstore.order.dto.CartAddReqDTO;
import com.chainstore.order.dto.OrderPreviewItemReqDTO;
import com.chainstore.order.dto.OrderPreviewReqDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.mapper.CartItemMapper;
import com.chainstore.order.model.CartItem;
import com.chainstore.order.service.OrderCheckoutService;
import com.chainstore.order.service.OrderQuoteService;
import com.chainstore.platform.api.MerchantSettingApi;
import com.chainstore.platform.api.MerchantSettings;
import com.chainstore.product.api.SellableSkuApi;
import com.chainstore.product.api.dto.FulfillmentType;
import com.chainstore.product.api.dto.SellableSku;
import com.chainstore.store.api.StoreLocationApi;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class OrderCheckoutServiceImpl implements OrderCheckoutService {

    private final MerchantSettingApi settings;
    private final StoreLocationApi stores;
    private final CartItemMapper carts;
    private final SellableSkuApi skus;
    private final StockApi stocks;
    private final OrderQuoteService quotes;

    @Override
    public CheckoutBO prepare(long customerId, OrderPreviewReqDTO request, LocalDateTime now) {
        long storeId = request.getStoreId();
        long stockLocationId = stores.stockLocation(storeId).getId();
        boolean pickup = request.getFulfillmentType() == OrderFulfillmentType.PICKUP;
        MerchantSettings rules = settings.currentReadOnly();
        if (pickup ? !rules.pickupEnabled() : !rules.expressEnabled()) {
            throw new BizException(OrderErrorCode.FULFILLMENT_NOT_ENABLED);
        }
        if (pickup && !stores.get(storeId).getPickupEnabled()) {
            throw new BizException(OrderErrorCode.PICKUP_NOT_SUPPORTED);
        }

        List<CheckoutItemBO> items = request.getCartItemIds() == null
                ? directItems(storeId, request.getItems())
                : cartItems(storeId, customerId, request.getCartItemIds());
        checkStock(stockLocationId, items);
        EnumSet<FulfillmentType> types = EnumSet.noneOf(FulfillmentType.class);
        items.forEach(item -> types.add(item.getSku().getFulfillmentType()));
        var checkout = CheckoutBO.builder().stockLocationId(stockLocationId).items(items);
        if (types.contains(FulfillmentType.EXPRESS_ONLY) && types.contains(FulfillmentType.PICKUP_ONLY)) {
            return checkout.fulfillmentConflict(true).build();
        }
        if (types.contains(pickup ? FulfillmentType.EXPRESS_ONLY : FulfillmentType.PICKUP_ONLY)) {
            throw new BizException(OrderErrorCode.FULFILLMENT_CONFLICT);
        }
        OrderFulfillmentTime time = OrderFulfillmentTime.calculate(now, items.stream()
                .map(item -> item.getSku().getPresaleLeadMinutes()).toList());
        return checkout.quote(quotes.quote(customerId, request, items))
                .earliestPickupTime(pickup ? time.earliestPickupTime() : null)
                .expectedShipDate(pickup ? null : time.expectedShipDate()).build();
    }

    private List<CheckoutItemBO> cartItems(long storeId, long customerId, List<Long> ids) {
        Map<Long, CartItem> selected = new HashMap<>();
        for (CartItem item : carts.listByCustomer(customerId)) {
            if (Boolean.TRUE.equals(item.getSelected())) {
                selected.put(item.getId(), item);
            }
        }
        List<CartItem> rows = ids.stream().map(id -> {
            CartItem item = selected.remove(id);
            if (item == null) {
                throw new BizException(OrderErrorCode.CART_ITEM_NOT_FOUND);
            }
            return item;
        }).toList();
        Map<Long, SellableSku> resolved = skus.resolve(rows.stream().map(CartItem::getHqSkuId).distinct().toList(), storeId);
        return rows.stream().map(row -> {
            SellableSku sku = requireSku(resolved, row.getHqSkuId(), row.getQty());
            List<CartOptionBO> options = CartOptionConvert.read(row.getOptionsJson());
            if (!sku.getHqProductId().equals(row.getHqProductId()) || !CartOptionConvert.matches(sku.getOptions(), options)) {
                throw new BizException(OrderErrorCode.PRODUCT_UNAVAILABLE);
            }
            return new CheckoutItemBO(row.getId(), sku, row.getQty(), options);
        }).toList();
    }

    private List<CheckoutItemBO> directItems(long storeId, List<OrderPreviewItemReqDTO> rows) {
        Map<Long, SellableSku> resolved = skus.resolve(rows.stream()
                .map(OrderPreviewItemReqDTO::getHqSkuId).distinct().toList(), storeId);
        return rows.stream().map(row -> {
            SellableSku sku = requireSku(resolved, row.getHqSkuId(), row.getQty());
            String normalized = CartOptionConvert.normalize(sku.getOptions(), row.getOptions());
            return new CheckoutItemBO(null, sku, row.getQty(), CartOptionConvert.read(normalized));
        }).toList();
    }

    private SellableSku requireSku(Map<Long, SellableSku> resolved, Long id, int qty) {
        if (qty < 1 || qty > CartAddReqDTO.MAX_QTY) {
            throw new BizException(OrderErrorCode.INVALID_QUANTITY);
        }
        SellableSku sku = resolved.get(id);
        if (sku == null || !id.equals(sku.getHqSkuId()) || !sku.getOnSale()) {
            throw new BizException(OrderErrorCode.PRODUCT_UNAVAILABLE);
        }
        return sku;
    }

    private void checkStock(long stockLocationId, List<CheckoutItemBO> items) {
        Map<Long, Long> required = new HashMap<>();
        for (CheckoutItemBO item : items) {
            required.merge(item.getSku().getSkuId(), (long) item.getQty(), Long::sum);
        }
        Map<Long, Integer> available = stocks.available(stockLocationId, required.keySet());
        required.forEach((skuId, qty) -> {
            if (qty > available.getOrDefault(skuId, 0)) {
                throw new BizException(OrderErrorCode.STOCK_NOT_ENOUGH);
            }
        });
    }
}
