package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.api.dto.OrderStatus.CANCELED;
import static com.chainstore.order.api.dto.OrderStatus.CREATED;
import static com.chainstore.order.api.dto.OrderStatus.PAID;
import static com.chainstore.order.enums.OrderLevel.ITEM;
import static com.chainstore.order.enums.OrderLevel.PAY;
import static com.chainstore.order.enums.OrderLevel.SHOP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.marketing.api.MemberCouponApi;
import com.chainstore.order.api.dto.PayOrderStatusDTO;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderOutboxService;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

class OrderPayApiImplTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-16T04:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private final LocalDateTime paidAt = LocalDateTime.now(clock).minusMinutes(1);
    private final OrderMapper orders = mock(OrderMapper.class);
    private final OrderOperateLogMapper logs = mock(OrderOperateLogMapper.class);
    private final MemberCouponApi coupons = mock(MemberCouponApi.class);
    private final OrderOutboxService outbox = mock(OrderOutboxService.class);
    private final StoreLocationApi storeLocations = mock(StoreLocationApi.class);
    private final OrderPayApiImpl payment = new OrderPayApiImpl(orders, logs, coupons, outbox, storeLocations,
            mock(SnowflakeIdGenerator.class), clock, JsonMapper.builder().build());

    private final Order pay = order(1, PAY);
    private final Order shop = order(2, SHOP);
    private final Order item = order(3, ITEM);

    @Test
    void paidRetryStopsAtTheLockedPayEvenWithDifferentPaymentDetails() {
        pay.setStatus(PAID);
        pay.setPayTime(paidAt);
        when(orders.selectPayOrderByIdForUpdate(1)).thenReturn(pay);
        MerchantContext.runAs(9L, () -> payment.markPaid(1, paidAt.plusDays(1), "retry"));
        assertThat(pay.getPayTime()).isEqualTo(paidAt);
        verify(orders).selectPayOrderByIdForUpdate(1);
        verifyNoMoreInteractions(orders);
        verifyNoInteractions(logs, coupons, outbox);
    }

    @ParameterizedTest
    @CsvSource({"100,", "100,'  '", "0,channel", "-1,channel"})
    void invalidChannelReferenceOrAmountCannotStartTransition(long amount, String payNo) {
        pay.setPayAmount(amount);
        when(orders.selectPayOrderByIdForUpdate(1)).thenReturn(pay);
        assertConflict(paidAt, payNo);
        verifyNoInteractions(logs, coupons, outbox);
    }

    @Test
    void missingPaymentTimeCannotStartTransition() {
        when(orders.selectPayOrderByIdForUpdate(1)).thenReturn(pay);
        assertConflict(null, "channel");
        verifyNoInteractions(logs, coupons, outbox);
    }

    @ParameterizedTest
    @CsvSource({"1,99,0", "1,101,0", "1,100,1", "1,101,-1", "2,100,0", "0,100,0"})
    void inconsistentLineTotalsCannotBePaid(int quantity, long amount, long freight) {
        prepare();
        shop.setFreightAmount(freight);
        item.setQuantity(quantity);
        item.setPayAmount(amount);
        assertConflict(paidAt, "channel");
        verifyNoInteractions(logs, coupons, outbox);
    }

    @ParameterizedTest
    @CsvSource({"0,1,1,1,1,1", "1,0,1,1,1,1", "1,1,0,1,1,1", "1,1,1,0,1,1", "1,1,1,1,0,1", "1,1,1,1,1,0",
            "2,1,1,1,1,1", "1,1,1,1,1,2"})
    void eachConditionalUpdateAndLogMustAffectOneRow(int itemRows, int itemLogs, int shopRows, int shopLogs,
            int payRows, int payLogs) {
        prepare();
        when(orders.updateItemStatus(item, CREATED)).thenReturn(itemRows);
        when(logs.insertItemLog(any(), eq(5L))).thenReturn(itemLogs);
        when(orders.updateShopStatus(shop, CREATED)).thenReturn(shopRows);
        when(logs.insertShopLog(any(), eq(5L))).thenReturn(shopLogs);
        when(orders.updatePayStatus(pay, CREATED)).thenReturn(payRows);
        when(logs.insertPayLog(any())).thenReturn(payLogs);
        assertConflict(paidAt, "channel");
        verifyNoInteractions(coupons, outbox);
    }

    @Test
    void getPayOrderStatusReturnsPickupFulfillmentSummaryForPaidOrder() {
        pay.setMerchantId(9L);
        pay.setOrderNo("202612161200000001");
        pay.setStatus(PAID);
        pay.setPayTime(paidAt);
        shop.setOrderNo("202612161200000002");
        shop.setFulfillmentType("PICKUP");
        shop.setPickupLocationId(55L);
        shop.setPickupDate(LocalDate.of(2026, 12, 17));
        shop.setPickupSlotStart(LocalTime.of(10, 0));
        shop.setPickupSlotEnd(LocalTime.of(11, 0));
        when(orders.selectPayOrderById(1)).thenReturn(pay);
        when(orders.selectShopOrdersByPayId(1)).thenReturn(List.of(shop));
        when(storeLocations.findByIds(List.of(55L)))
                .thenReturn(List.of(LocationInfo.builder().id(55L).name("徐汇门店").build()));

        PayOrderStatusDTO dto = MerchantContext.callAs(9L, () -> payment.getPayOrderStatus(1));
        assertThat(dto).isEqualTo(PayOrderStatusDTO.builder()
                .payOrderId(1L)
                .payOrderNo("202612161200000001")
                .shopOrderId(2L)
                .shopOrderNo("202612161200000002")
                .merchantId(9L)
                .customerId(7L)
                .payAmount(100L)
                .status(PAID)
                .expiredAt(null)
                .paidAt(paidAt)
                .fulfillmentType("PICKUP")
                .pickupLocationName("徐汇门店")
                .pickupDate(LocalDate.of(2026, 12, 17))
                .pickupSlotStart(LocalTime.of(10, 0))
                .pickupSlotEnd(LocalTime.of(11, 0))
                .expectedShipDate(null)
                .build());
    }

    @Test
    void getPayOrderStatusReturnsCanceledOrderWithExpectedShipDateAndRejectsOtherCustomer() {
        pay.setMerchantId(9L);
        pay.setOrderNo("202612161200000011");
        pay.setStatus(CANCELED);
        shop.setOrderNo("202612161200000012");
        shop.setFulfillmentType("EXPRESS");
        shop.setExpectedShipDate(LocalDate.of(2026, 12, 20));
        when(orders.selectPayOrderById(1)).thenReturn(pay);
        when(orders.selectShopOrdersByPayId(1)).thenReturn(List.of(shop));

        try {
            SecurityContextHolder.getContext().setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated(LoginUser.customer(7L), null, List.of()));
            PayOrderStatusDTO dto = MerchantContext.callAs(9L, () -> payment.getPayOrderStatus(1));
            assertThat(dto.getStatus()).isEqualTo(CANCELED);
            assertThat(dto.getFulfillmentType()).isEqualTo("EXPRESS");
            assertThat(dto.getExpectedShipDate()).isEqualTo(LocalDate.of(2026, 12, 20));
            assertThat(dto.getPickupLocationName()).isNull();
            verifyNoInteractions(storeLocations);

            SecurityContextHolder.getContext().setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated(LoginUser.customer(99L), null, List.of()));
            assertThatThrownBy(() -> MerchantContext.callAs(9L, () -> payment.getPayOrderStatus(1)))
                    .isInstanceOfSatisfying(BizException.class,
                            ex -> assertThat(ex.errorCode()).isEqualTo(ORDER_NOT_FOUND));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void getPayOrderStatusThrowsNotFoundWhenMissing() {
        when(orders.selectPayOrderById(999L)).thenReturn(null);
        assertThatThrownBy(() -> MerchantContext.callAs(9L, () -> payment.getPayOrderStatus(999L)))
                .isInstanceOfSatisfying(BizException.class,
                        ex -> assertThat(ex.errorCode()).isEqualTo(ORDER_NOT_FOUND));
    }

    private void prepare() {
        shop.setPromotionDetail("{\"memberCouponId\":\"42\"}");
        when(orders.selectPayOrderByIdForUpdate(1)).thenReturn(pay);
        when(orders.selectShopOrdersByPayId(1)).thenReturn(List.of(shop));
        when(orders.selectItemsByShopId(2, 5)).thenReturn(List.of(item));
    }

    private Order order(long id, OrderLevel level) {
        Order order = new Order();
        order.setId(id);
        order.setLevel(level);
        order.setStatus(CREATED);
        order.setLocationId(5L);
        order.setCustomerId(7L);
        order.setMemberId(8L);
        order.setQuantity(1);
        order.setPayAmount(100L);
        return order;
    }

    private void assertConflict(LocalDateTime time, String payNo) {
        assertThatThrownBy(() -> MerchantContext.runAs(9L, () -> payment.markPaid(1, time, payNo)))
                .isInstanceOfSatisfying(BizException.class,
                        failure -> assertThat(failure.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
    }
}
