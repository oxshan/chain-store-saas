package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.chainstore.common.error.BizException;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.marketing.api.MemberCouponApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.member.api.dto.PointsQuoteDTO;
import com.chainstore.order.bo.CheckoutBO;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.bo.OrderQuoteBO;
import com.chainstore.order.bo.OrderReservationBO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.product.api.dto.SellableSku;
import com.chainstore.store.api.PickupSlotApi;
import com.chainstore.store.api.dto.PickupSlot;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class OrderReservationServiceImplTest {

    private final StockApi stocks = mock();
    private final PickupSlotApi slots = mock();
    private final MemberCouponApi coupons = mock();
    private final PointsApi points = mock();
    private final OrderReservationServiceImpl service = new OrderReservationServiceImpl(
            stocks, slots, coupons, points, JsonMapper.builder().build());

    @Test
    void reservesInOrderUsingActualSkuCouponInstanceAndAppliedPoints() {
        LocalDate date = LocalDate.of(2027, 1, 1);
        PickupSlot slot = PickupSlot.builder().date(date).start(LocalTime.NOON).end(LocalTime.of(13, 0)).build();
        service.reserve(request(new OrderPromotionSnapshot(List.of(), 0, 71L, 0).toJson(0), 30)
                .fulfillmentType(OrderFulfillmentType.PICKUP).pickupSlot(slot).build());

        var order = inOrder(stocks, slots, coupons, points);
        order.verify(stocks).deduct(10, List.of(new StockLine(21L, 1), new StockLine(22L, 5)), "SHOP");
        order.verify(slots).reserve(11, date, LocalTime.NOON, "SHOP");
        order.verify(coupons).lock(31, 71, 51);
        order.verify(points).use(41, 30, "SHOP");
        order.verifyNoMoreInteractions();
    }

    @Test
    void expressWithoutDiscountsOnlyDeductsStock() {
        service.reserve(request(new OrderPromotionSnapshot(List.of(), 0, null, 0).toJson(0), 0).build());
        verify(stocks).deduct(10, List.of(new StockLine(21L, 1), new StockLine(22L, 5)), "SHOP");
        verifyNoInteractions(slots, coupons, points);
    }

    @Test
    void invalidCouponDetailStopsBeforePoints() {
        assertThatThrownBy(() -> service.reserve(request("{\"couponAmount\":5}", 30).build()))
                .isInstanceOf(BizException.class);
        verifyNoInteractions(coupons, points);
    }

    private OrderReservationBO.OrderReservationBOBuilder request(String detail, int used) {
        var totals = new PricingAmounts(6, 600L, 0L, 0L, used, (long) used, 0L, 600L - used);
        var quote = new OrderQuoteBO(List.of(), totals, List.of(), new PointsQuoteDTO(100, 100), detail);
        var checkout = CheckoutBO.builder().stockLocationId(10L).quote(quote)
                .items(List.of(item(22, 2), item(21, 1), item(22, 3))).build();
        return OrderReservationBO.builder().checkout(checkout).storeId(11L).customerId(31L).memberId(41L)
                .shopOrderId(51L).shopOrderNo("SHOP").fulfillmentType(OrderFulfillmentType.EXPRESS);
    }

    private CheckoutItemBO item(long skuId, int quantity) {
        SellableSku sku = SellableSku.builder().hqSkuId(skuId + 100).skuId(skuId).build();
        return new CheckoutItemBO(null, sku, quantity, List.of());
    }
}
