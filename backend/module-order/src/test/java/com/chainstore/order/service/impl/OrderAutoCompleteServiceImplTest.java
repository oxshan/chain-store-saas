package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.api.dto.OrderStatus.CANCELED;
import static com.chainstore.order.api.dto.OrderStatus.CLOSED;
import static com.chainstore.order.api.dto.OrderStatus.COMPLETED;
import static com.chainstore.order.api.dto.OrderStatus.RECEIVED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

class OrderAutoCompleteServiceImplTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-16T04:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private final LocalDateTime now = LocalDateTime.now(clock);
    private final OrderMapper orderMapper = mock(OrderMapper.class);
    private final OrderOperateLogMapper logMapper = mock(OrderOperateLogMapper.class);
    private final SnowflakeIdGenerator idGenerator = mock(SnowflakeIdGenerator.class);
    private final AtomicLong seq = new AtomicLong(6000L);

    private final OrderAutoCompleteServiceImpl service = new OrderAutoCompleteServiceImpl(
            orderMapper, logMapper, idGenerator, clock);

    @BeforeEach
    void setUp() {
        when(idGenerator.nextId()).thenAnswer(inv -> seq.incrementAndGet());
    }

    @Test
    void autoCompleteReturnsFalseWhenNotReceivedOrNotExpired() {
        Order notExpired = shopOrder(100L, 50L, RECEIVED, now.plusSeconds(1));
        when(orderMapper.selectShopOrderByIdForUpdate(100L)).thenReturn(notExpired);
        assertThat(MerchantContext.callAs(1L, () -> service.autoCompleteIfExpired(100L))).isFalse();

        Order completed = shopOrder(101L, 50L, COMPLETED, null);
        when(orderMapper.selectShopOrderByIdForUpdate(101L)).thenReturn(completed);
        assertThat(MerchantContext.callAs(1L, () -> service.autoCompleteIfExpired(101L))).isFalse();

        verify(orderMapper, never()).updateShopComplete(any(), any());
    }

    @ParameterizedTest
    @CsvSource({"NONE, APPLIED", "NONE, IN_PROGRESS", "IN_PROGRESS, NONE", "UNKNOWN, NONE", "NONE, UNKNOWN"})
    void autoCompleteBlocksActiveOrUnknownAfterSale(String shopReverse, String itemReverse) {
        Order shop = shopOrder(200L, 50L, RECEIVED, now.minusMinutes(5));
        shop.setReverseStatus(shopReverse);
        Order normalItem = itemOrder(201L, 200L, 50L, RECEIVED, "NONE");
        Order activeAfterSaleItem = itemOrder(202L, 200L, 50L, RECEIVED, itemReverse);

        when(orderMapper.selectShopOrderByIdForUpdate(200L)).thenReturn(shop);
        when(orderMapper.selectItemsByShopIdForUpdate(200L, 10L)).thenReturn(List.of(normalItem, activeAfterSaleItem));

        boolean changed = MerchantContext.callAs(1L, () -> service.autoCompleteIfExpired(200L));

        assertThat(changed).isFalse();
        verify(orderMapper, never()).updateItemComplete(any(), any());
        verify(orderMapper, never()).updateShopComplete(any(), any());
        verifyNoInteractions(logMapper);
    }

    @Test
    void allRefundedClosedItemsDoNotCompleteShopOrPay() {
        Order shop = shopOrder(210L, 50L, RECEIVED, now);
        shop.setReverseStatus("REFUNDED");
        Order item = itemOrder(211L, 210L, 50L, CLOSED, "REFUNDED");
        when(orderMapper.selectShopOrderByIdForUpdate(210L)).thenReturn(shop);
        when(orderMapper.selectItemsByShopIdForUpdate(210L, 10L)).thenReturn(List.of(item));

        assertThat(MerchantContext.callAs(1L, () -> service.autoCompleteIfExpired(210L))).isFalse();
        verify(orderMapper, never()).updateItemComplete(any(), any());
        verify(orderMapper, never()).updateShopComplete(any(), any());
        verify(orderMapper, never()).updatePayComplete(any(), any());
        verifyNoInteractions(logMapper);
    }

    @ParameterizedTest
    @CsvSource({"CLOSED, PARTIAL_REFUNDED", "CANCELED, REFUNDED", "SHIPPED, REFUNDED"})
    void otherForwardStatesStillConflict(OrderStatus status, String reverseStatus) {
        Order shop = shopOrder(220L, 50L, RECEIVED, now);
        Order item = itemOrder(221L, 220L, 50L, status, reverseStatus);
        when(orderMapper.selectShopOrderByIdForUpdate(220L)).thenReturn(shop);
        when(orderMapper.selectItemsByShopIdForUpdate(220L, 10L)).thenReturn(List.of(item));

        assertThatThrownBy(() -> MerchantContext.callAs(1L, () -> service.autoCompleteIfExpired(220L)))
                .isInstanceOfSatisfying(BizException.class,
                        error -> assertThat(error.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
        verify(orderMapper, never()).updateItemComplete(any(), any());
        verifyNoInteractions(logMapper);
    }

    @Test
    void closedRefundedShopStaysClosedEvenWithExpiredDeadline() {
        Order shop = shopOrder(250L, 50L, CLOSED, now.minusMinutes(1));
        shop.setReverseStatus("REFUNDED");
        when(orderMapper.selectShopOrderByIdForUpdate(250L)).thenReturn(shop);

        assertThat(MerchantContext.callAs(1L, () -> service.autoCompleteIfExpired(250L))).isFalse();
        assertThat(shop.getStatus()).isEqualTo(CLOSED);
        verify(orderMapper, never()).updateShopComplete(any(), any());
        verifyNoInteractions(logMapper);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"NONE", "CLOSED", "REJECTED", "COMPLETED", "PARTIAL_REFUNDED", "REFUNDED"})
    void autoCompleteAdvancesThreeLevelsWhenTerminalReverseStatusAndAllShopsDone(String reverseStatus) {
        Order shop = shopOrder(300L, 60L, RECEIVED, now);
        shop.setReverseStatus(reverseStatus);
        Order canceledSibling = shopOrder(301L, 60L, CANCELED, null);
        Order item1 = itemOrder(302L, 300L, 60L, RECEIVED, reverseStatus);
        Order item2 = itemOrder(303L, 300L, 60L, RECEIVED, "COMPLETED");
        Order pay = payOrder(60L, RECEIVED);

        when(orderMapper.selectShopOrderByIdForUpdate(300L)).thenReturn(shop);
        when(orderMapper.selectItemsByShopIdForUpdate(300L, 10L)).thenReturn(List.of(item1, item2));
        when(orderMapper.updateItemComplete(any(), eq(RECEIVED))).thenReturn(1);
        when(logMapper.insertItemLog(any(), eq(10L))).thenReturn(1);
        when(orderMapper.updateShopComplete(shop, RECEIVED)).thenReturn(1);
        when(logMapper.insertShopLog(any(), eq(10L))).thenReturn(1);
        when(orderMapper.selectPayOrderByIdForUpdate(60L)).thenReturn(pay);
        when(orderMapper.selectShopOrdersByPayId(60L)).thenReturn(List.of(shop, canceledSibling));
        when(orderMapper.updatePayComplete(pay, RECEIVED)).thenReturn(1);
        when(logMapper.insertPayLog(any())).thenReturn(1);

        boolean changed = MerchantContext.callAs(1L, () -> service.autoCompleteIfExpired(300L));

        assertThat(changed).isTrue();
        assertThat(item1.getStatus()).isEqualTo(COMPLETED);
        assertThat(item1.getCompleteTime()).isEqualTo(now);
        assertThat(shop.getStatus()).isEqualTo(COMPLETED);
        assertThat(shop.getCompleteTime()).isEqualTo(now);
        assertThat(shop.getExpiredAt()).isNull();
        assertThat(pay.getStatus()).isEqualTo(COMPLETED);
        assertThat(pay.getCompleteTime()).isEqualTo(now);
        assertThat(pay.getExpiredAt()).isNull();

        ArgumentCaptor<OrderOperateLog> logCaptor = ArgumentCaptor.forClass(OrderOperateLog.class);
        verify(logMapper).insertPayLog(logCaptor.capture());
        assertThat(logCaptor.getValue().getOperatorType()).isEqualTo("SYSTEM");
        assertThat(logCaptor.getValue().getOperatorId()).isNull();
    }

    private static Order payOrder(long id, OrderStatus status) {
        Order order = new Order();
        order.setId(id);
        order.setLevel(OrderLevel.PAY);
        order.setStatus(status);
        order.setVersion(0);
        return order;
    }

    private static Order shopOrder(long id, long payId, OrderStatus status, LocalDateTime expiredAt) {
        Order order = new Order();
        order.setId(id);
        order.setLevel(OrderLevel.SHOP);
        order.setParentOrderId(payId);
        order.setPayOrderId(payId);
        order.setLocationId(10L);
        order.setStatus(status);
        order.setExpiredAt(expiredAt);
        order.setVersion(0);
        return order;
    }

    private static Order itemOrder(long id, long shopId, long payId, OrderStatus status, String reverseStatus) {
        Order order = new Order();
        order.setId(id);
        order.setLevel(OrderLevel.ITEM);
        order.setParentOrderId(shopId);
        order.setPayOrderId(payId);
        order.setLocationId(10L);
        order.setStatus(status);
        order.setReverseStatus(reverseStatus);
        order.setVersion(0);
        return order;
    }
}
