package com.chainstore.order.convert;

import com.chainstore.order.bo.CartOptionBO;
import com.chainstore.order.dto.CartAddReqDTO;
import com.chainstore.order.dto.CartGroupRspDTO;
import com.chainstore.order.dto.CartItemRspDTO;
import com.chainstore.order.dto.CartRspDTO;
import com.chainstore.order.enums.CartInvalidReason;
import com.chainstore.order.model.CartItem;
import com.chainstore.product.api.dto.FulfillmentType;
import com.chainstore.product.api.dto.SellableSku;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public final class CartConvert {

    private CartConvert() {
    }

    public static CartItem toItem(long customerId, SellableSku sku, CartAddReqDTO request) {
        String normalized = CartOptionConvert.normalize(sku.getOptions(), request.getOptions());
        CartItem item = new CartItem();
        item.setCustomerId(customerId);
        item.setHqProductId(sku.getHqProductId());
        item.setHqSkuId(sku.getHqSkuId());
        item.setOptionsJson(normalized);
        item.setOptionsHash(CartOptionConvert.hash(normalized));
        item.setQty(request.getQty());
        item.setSelected(true);
        return item;
    }

    public static CartItemRspDTO toResponse(CartItem item, SellableSku sku, int stock, String imageUrl) {
        List<CartOptionBO> options = CartOptionConvert.read(item.getOptionsJson());
        return CartItemRspDTO.builder()
                .id(item.getId()).hqProductId(item.getHqProductId()).hqSkuId(item.getHqSkuId())
                .qty(item.getQty()).selected(item.getSelected())
                .options(options.stream().map(CartOptionConvert::toResponse).toList())
                .availableStock(stock)
                .title(sku == null ? null : sku.getTitle())
                .specText(sku == null ? null : sku.getSpecText())
                .mainImageUrl(imageUrl)
                .price(sku == null ? null : sku.getPrice())
                .fulfillmentType(sku == null ? null : sku.getFulfillmentType())
                .invalidReason(invalidReason(sku, stock, options))
                .build();
    }

    private static CartInvalidReason invalidReason(SellableSku sku, int stock, List<CartOptionBO> options) {
        if (sku == null) {
            return CartInvalidReason.NOT_AVAILABLE;
        }
        if (!sku.getOnSale()) {
            return CartInvalidReason.OFF_SHELF;
        }
        if (stock <= 0) {
            return CartInvalidReason.OUT_OF_STOCK;
        }
        return CartOptionConvert.matches(sku.getOptions(), options) ? null : CartInvalidReason.OPTIONS_CHANGED;
    }

    public static CartRspDTO summarize(long storeId, List<CartItemRspDTO> items) {
        List<CartItemRspDTO> valid = items.stream().filter(item -> item.getInvalidReason() == null).toList();
        List<CartItemRspDTO> invalid = items.stream().filter(item -> item.getInvalidReason() != null).toList();
        List<CartItemRspDTO> selected = valid.stream().filter(CartItemRspDTO::getSelected).toList();
        Map<FulfillmentType, List<CartItemRspDTO>> grouped = selected.stream()
                .collect(Collectors.groupingBy(CartItemRspDTO::getFulfillmentType,
                        () -> new EnumMap<>(FulfillmentType.class), Collectors.toList()));
        boolean conflict = grouped.containsKey(FulfillmentType.EXPRESS_ONLY)
                && grouped.containsKey(FulfillmentType.PICKUP_ONLY);
        return CartRspDTO.builder()
                .storeId(storeId).validItems(valid).invalidItems(invalid)
                .selectedQty(quantity(selected)).selectedAmount(amount(selected))
                .allSelected(!valid.isEmpty() && selected.size() == valid.size())
                .fulfillmentConflict(conflict)
                .groups(conflict ? grouped.entrySet().stream()
                        .map(entry -> group(entry.getKey(), entry.getValue())).toList() : List.of())
                .build();
    }

    private static CartGroupRspDTO group(FulfillmentType type, List<CartItemRspDTO> items) {
        return CartGroupRspDTO.builder()
                .fulfillmentType(type)
                .itemIds(items.stream().map(CartItemRspDTO::getId).toList())
                .selectedQty(quantity(items)).selectedAmount(amount(items))
                .build();
    }

    private static int quantity(List<CartItemRspDTO> items) {
        return items.stream().mapToInt(CartItemRspDTO::getQty).sum();
    }

    private static long amount(List<CartItemRspDTO> items) {
        return items.stream().mapToLong(item -> item.getPrice() * item.getQty()).sum();
    }
}
