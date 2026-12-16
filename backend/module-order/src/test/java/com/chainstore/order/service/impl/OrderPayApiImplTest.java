package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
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
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.marketing.api.MemberCouponApi;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderOutboxService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

class OrderPayApiImplTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-16T04:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private final LocalDateTime paidAt = LocalDateTime.now(clock).minusMinutes(1);
    private final OrderMapper orders = mock(OrderMapper.class);
    private final OrderOperateLogMapper logs = mock(OrderOperateLogMapper.class);
    private final MemberCouponApi coupons = mock(MemberCouponApi.class);
    private final OrderOutboxService outbox = mock(OrderOutboxService.class);
    private final OrderPayApiImpl payment = new OrderPayApiImpl(orders, logs, coupons, outbox,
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
