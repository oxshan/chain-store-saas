package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.member.api.PointsBizType;
import com.chainstore.member.api.dto.PointsChangeDTO;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.api.event.OrderPaidEvent;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.Order;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class OrderPaidPointsServiceImplTest {

    private final OrderMapper orders = mock(OrderMapper.class);
    private final AfterSaleMapper sales = mock(AfterSaleMapper.class);
    private final MemberApi members = mock(MemberApi.class);
    private final PointsApi points = mock(PointsApi.class);
    private final OrderPaidPointsServiceImpl service = new OrderPaidPointsServiceImpl(orders, sales, members, points);
    private final OrderPaidEvent event = new OrderPaidEvent(1L, 2L, "PAY-2", LocalDateTime.parse("2026-12-16T10:00:00"));
    private final Order pay = new Order();
    private final Order shop = new Order();

    @BeforeEach
    void prepare() {
        for (Order order : List.of(pay, shop)) {
            order.setMerchantId(1L);
            order.setCustomerId(3L);
            order.setMemberId(4L);
            order.setStatus(OrderStatus.PAID);
            order.setPayTime(event.getPaidAt().plusNanos(123_000_000));
            order.setPayAmount(321L);
        }
        pay.setId(2L);
        pay.setLevel(OrderLevel.PAY);
        pay.setOrderNo("PAY-2");
        shop.setId(5L);
        shop.setParentOrderId(2L);
        shop.setPayOrderId(2L);
        shop.setReverseStatus("NONE");
        when(orders.selectShopOrdersByPayId(2L)).thenReturn(List.of(shop));
        when(orders.selectShopOrderByIdForUpdate(5L)).thenReturn(shop);
        when(orders.selectPayOrderByIdForUpdate(2L)).thenReturn(pay);
        when(members.findMemberId(3L)).thenReturn(Optional.of(4L));
    }

    @Test
    void postsActualPaymentInEventMerchant() {
        when(points.earn(4L, 321L, "PAY-2")).thenAnswer(invocation -> {
            assertThat(MerchantContext.require()).isOne();
            return new PointsChangeDTO(6, 4, PointsBizType.EARN, 3, 3, false);
        });
        assertThat(service.handleOrderPaid(event)).isEqualTo(3);
        assertThat(MerchantContext.get()).isNull();
    }

    @Test
    void closedReplayRequiresOriginalEvenForZero() {
        pay.setStatus(OrderStatus.CLOSED);
        reject();
        when(points.findOriginalEarnedPoints(4L, "PAY-2")).thenReturn(OptionalInt.of(0));
        assertThat(service.handleOrderPaid(event)).isZero();
        verify(points, never()).earn(4L, 321L, "PAY-2");
    }

    @ParameterizedTest
    @EnumSource(value = AfterSaleStatus.class, names = {"REFUNDING", "REFUNDED"})
    void refundHistoryBlocksLateFirstAwardEvenBeforeShopSynchronization(AfterSaleStatus status) {
        var sale = new AfterSale();
        sale.setStatus(status);
        when(sales.selectHistoryForUpdate(5L)).thenReturn(List.of(sale));
        reject();
    }

    @Test
    void invalidPaymentOrOriginalMembershipCannotEarn() {
        pay.setStatus(OrderStatus.CREATED);
        reject();
        pay.setStatus(OrderStatus.CANCELED);
        reject();
        pay.setStatus(OrderStatus.PAID);
        pay.setPayAmount(-1L);
        reject();
        pay.setPayAmount(321L);
        shop.setMemberId(9L);
        reject();
        shop.setMemberId(4L);
        when(members.findMemberId(3L)).thenReturn(Optional.empty());
        reject();
    }

    @Test
    void inconsistentShopPaymentCannotTriggerFirstAward() {
        shop.setPayAmount(320L);
        reject();
        shop.setPayAmount(321L);
        shop.setPayTime(null);
        reject();
    }

    @Test
    void rejectsMismatchedPosting() {
        when(points.earn(4L, 321L, "PAY-2")).thenReturn(new PointsChangeDTO(6, 7, PointsBizType.EARN, 3, 3, false));
        assertThatThrownBy(() -> service.handleOrderPaid(event)).isInstanceOf(BizException.class);
    }

    private void reject() {
        assertThatThrownBy(() -> service.handleOrderPaid(event)).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(OrderErrorCode.ORDER_STATUS_CONFLICT));
        verify(points, never()).earn(4L, 321L, "PAY-2");
        assertThat(MerchantContext.get()).isNull();
    }
}
