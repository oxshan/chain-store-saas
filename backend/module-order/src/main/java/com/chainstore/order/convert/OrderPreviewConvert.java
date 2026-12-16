package com.chainstore.order.convert;

import com.chainstore.common.storage.ObjectStorage;
import com.chainstore.marketing.api.dto.ApplicableCouponDTO;
import com.chainstore.order.bo.CheckoutBO;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.bo.OrderQuoteBO;
import com.chainstore.order.dto.OrderAmountsRspDTO;
import com.chainstore.order.dto.OrderPreviewCouponRspDTO;
import com.chainstore.order.dto.OrderPreviewGroupRspDTO;
import com.chainstore.order.dto.OrderPreviewItemRspDTO;
import com.chainstore.order.dto.OrderPreviewReqDTO;
import com.chainstore.order.dto.OrderPreviewRspDTO;
import com.chainstore.order.service.impl.PricingAmounts;
import com.chainstore.product.api.dto.FulfillmentType;
import com.chainstore.product.api.dto.SellableSku;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;

public final class OrderPreviewConvert {

    private OrderPreviewConvert() {
    }

    public static OrderPreviewRspDTO response(OrderPreviewReqDTO request, CheckoutBO checkout,
            ObjectProvider<ObjectStorage> storage) {
        OrderQuoteBO quote = checkout.getQuote();
        boolean conflict = checkout.isFulfillmentConflict();
        List<OrderPreviewItemRspDTO> items = new ArrayList<>();
        for (CheckoutItemBO line : checkout.getItems()) {
            int index = items.size();
            SellableSku sku = line.getSku();
            items.add(OrderPreviewItemRspDTO.builder().itemIndex(index).cartItemId(line.getCartItemId())
                    .hqProductId(sku.getHqProductId()).hqSkuId(sku.getHqSkuId())
                    .title(sku.getTitle()).specText(sku.getSpecText())
                    .mainImageUrl(OrderImageConvert.imageUrl(sku.getImageKey(), storage))
                    .options(line.getOptions().stream().map(CartOptionConvert::toResponse).toList())
                    .price(sku.getPrice()).qty(line.getQty()).fulfillmentType(sku.getFulfillmentType())
                    .presaleLeadMinutes(sku.getPresaleLeadMinutes())
                    .amounts(conflict ? null : amounts(quote.getItems().get(index))).build());
        }
        var coupons = conflict ? List.<OrderPreviewCouponRspDTO>of()
                : quote.getCoupons().stream().map(OrderPreviewConvert::coupon).toList();
        return OrderPreviewRspDTO.builder().storeId(request.getStoreId()).fulfillmentType(request.getFulfillmentType())
                .fulfillmentConflict(conflict).groups(conflict ? groups(items) : List.of()).items(items)
                .totals(conflict ? null : amounts(quote.getTotals()))
                .availableCoupons(coupons.stream().filter(OrderPreviewCouponRspDTO::getUsable).toList())
                .unavailableCoupons(coupons.stream().filter(coupon -> !coupon.getUsable()).toList())
                .memberCouponId(conflict ? null : request.getMemberCouponId())
                .usablePoints(conflict ? 0 : quote.getMaxPoints().getUsablePoints())
                .maxPointsAmount(conflict ? 0L : quote.getMaxPoints().getDeductAmount())
                .earliestPickupTime(checkout.getEarliestPickupTime()).expectedShipDate(checkout.getExpectedShipDate())
                .build();
    }

    private static OrderPreviewCouponRspDTO coupon(ApplicableCouponDTO coupon) {
        return OrderPreviewCouponRspDTO.builder().memberCouponId(coupon.getMemberCouponId())
                .templateId(coupon.getTemplateId()).name(coupon.getName()).type(coupon.getType())
                .thresholdAmount(coupon.getThresholdAmount()).discountAmount(coupon.getDiscountAmount())
                .discountRate(coupon.getDiscountRate()).maxDiscountAmount(coupon.getMaxDiscountAmount())
                .validStart(coupon.getValidStart()).validEnd(coupon.getValidEnd()).usable(coupon.isUsable())
                .estimatedDiscountAmount(coupon.getEstimatedDiscountAmount()).unusableReason(coupon.getUnusableReason())
                .build();
    }

    private static OrderAmountsRspDTO amounts(PricingAmounts amounts) {
        return OrderAmountsRspDTO.builder().goodsAmount(amounts.goodsAmount())
                .fullReductionAmount(amounts.fullReductionAmount()).couponAmount(amounts.couponAmount())
                .promotionAmount(amounts.promotionAmount()).pointsUsed(amounts.pointsUsed())
                .pointsAmount(amounts.pointsAmount()).freightAmount(amounts.freightAmount())
                .payAmount(amounts.payAmount()).build();
    }

    private static List<OrderPreviewGroupRspDTO> groups(List<OrderPreviewItemRspDTO> items) {
        var grouped = items.stream().collect(Collectors.groupingBy(OrderPreviewItemRspDTO::getFulfillmentType,
                () -> new EnumMap<>(FulfillmentType.class), Collectors.toList()));
        return grouped.entrySet().stream().map(entry -> {
            List<OrderPreviewItemRspDTO> rows = entry.getValue();
            return OrderPreviewGroupRspDTO.builder().fulfillmentType(entry.getKey())
                    .itemIndexes(rows.stream().map(OrderPreviewItemRspDTO::getItemIndex).toList())
                    .itemIds(rows.stream().map(OrderPreviewItemRspDTO::getCartItemId).filter(Objects::nonNull).toList())
                    .selectedQty(rows.stream().mapToInt(OrderPreviewItemRspDTO::getQty).sum())
                    .selectedAmount(rows.stream().mapToLong(row -> row.getPrice() * row.getQty()).sum()).build();
        }).toList();
    }
}
