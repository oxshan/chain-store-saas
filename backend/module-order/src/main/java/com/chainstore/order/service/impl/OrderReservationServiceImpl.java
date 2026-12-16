package com.chainstore.order.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.marketing.api.MemberCouponApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.CheckoutBO;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.bo.OrderQuoteBO;
import com.chainstore.order.bo.OrderReservationBO;
import com.chainstore.order.convert.OrderPromotionConvert;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.service.OrderReservationService;
import com.chainstore.store.api.PickupSlotApi;
import com.chainstore.store.api.dto.PickupSlot;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class OrderReservationServiceImpl implements OrderReservationService {

    private final StockApi stocks;
    private final PickupSlotApi slots;
    private final MemberCouponApi coupons;
    private final PointsApi points;
    private final JsonMapper json;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void reserve(OrderReservationBO reservation) {
        CheckoutBO checkout = reservation.getCheckout();
        if (checkout.isFulfillmentConflict()) {
            throw new BizException(OrderErrorCode.FULFILLMENT_CONFLICT);
        }
        OrderQuoteBO quote = checkout.getQuote();
        if (quote == null || quote.getTotals() == null || quote.getPromotionDetail() == null) {
            throw new BizException(OrderErrorCode.QUOTE_INVALID);
        }
        String shopOrderNo = reservation.getShopOrderNo();
        stocks.deduct(checkout.getStockLocationId(), stockLines(checkout.getItems()), shopOrderNo);
        if (reservation.getFulfillmentType() == OrderFulfillmentType.PICKUP) {
            PickupSlot slot = reservation.getPickupSlot();
            if (slot == null || slot.getDate() == null || slot.getStart() == null) {
                throw new BizException(OrderErrorCode.PICKUP_SLOT_REQUIRED);
            }
            slots.reserve(reservation.getStoreId(), slot.getDate(), slot.getStart(), shopOrderNo);
        }
        Long couponId = OrderPromotionConvert.memberCouponId(json, quote.getPromotionDetail());
        if (couponId != null) {
            coupons.lock(reservation.getCustomerId(), couponId, reservation.getShopOrderId());
        }
        int pointsUsed = quote.getTotals().pointsUsed();
        if (pointsUsed > 0) {
            points.use(reservation.getMemberId(), pointsUsed, shopOrderNo);
        }
    }

    private List<StockLine> stockLines(List<CheckoutItemBO> items) {
        Map<Long, Integer> quantities = new TreeMap<>();
        for (CheckoutItemBO item : items) {
            quantities.merge(item.getSku().getSkuId(), item.getQty(), Math::addExact);
        }
        return quantities.entrySet().stream().map(entry -> new StockLine(entry.getKey(), entry.getValue())).toList();
    }
}
