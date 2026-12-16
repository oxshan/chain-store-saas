package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.api.event.OrderPaidEvent;
import com.chainstore.order.api.event.OrderUnpaidTimeoutEvent;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OrderOutboxServiceImplTest {

    private static final String ORDER_NO = "202612160000000073";
    private static final LocalDateTime EXPIRED_AT = LocalDateTime.parse("2026-12-16T12:30:00.123");

    private final OrderMapper orders = mock(OrderMapper.class);
    private final MqOutbox outbox = mock(MqOutbox.class);
    private final OrderOutboxServiceImpl service = new OrderOutboxServiceImpl(orders, outbox);
    private final Order pay = new Order();

    @BeforeEach
    void setUp() {
        pay.setOrderNo(ORDER_NO);
        pay.setStatus(OrderStatus.CREATED);
        pay.setExpiredAt(EXPIRED_AT);
        pay.setPayAmount(100L);
        when(orders.selectPayOrderById(73L)).thenReturn(pay);
    }

    @Test
    void schedulesTimeoutAtThePersistedExpiry() {
        var event = new OrderUnpaidTimeoutEvent(11L, 73L, ORDER_NO, EXPIRED_AT);
        when(outbox.publishAt("order-unpaid-timeout", null, "order-unpaid-timeout:" + ORDER_NO, event, EXPIRED_AT))
                .thenReturn(true);
        assertThat(MerchantContext.callAs(11L, () -> service.registerUnpaidTimeout(73L))).isTrue();
    }

    @Test
    void publishesZeroAmountPaymentImmediatelyWithoutChannelNumber() {
        pay.setPayAmount(0L);
        pay.setStatus(OrderStatus.PAID);
        pay.setPayTime(EXPIRED_AT.minusMinutes(10));
        var event = new OrderPaidEvent(12L, 73L, ORDER_NO, pay.getPayTime());
        when(outbox.publish("order-paid", null, "order-paid:" + ORDER_NO, event)).thenReturn(true, false);
        MerchantContext.runAs(12L, () -> {
            assertThat(service.registerPaid(73L)).isTrue();
            assertThat(service.registerPaid(73L)).isFalse();
        });
    }

    @Test
    void rejectsWrongStateZeroAmountTimeoutAndMissingBusinessTimes() {
        MerchantContext.runAs(11L, () -> {
            assertConflict(() -> service.registerPaid(73L));
            pay.setPayAmount(0L);
            assertConflict(() -> service.registerUnpaidTimeout(73L));
            pay.setPayAmount(100L);
            pay.setStatus(OrderStatus.PAID);
            assertConflict(() -> service.registerUnpaidTimeout(73L));
            assertConflict(() -> service.registerPaid(73L));
            pay.setStatus(OrderStatus.CREATED);
            pay.setExpiredAt(null);
            assertConflict(() -> service.registerUnpaidTimeout(73L));
        });
        verifyNoInteractions(outbox);
    }

    private void assertConflict(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(OrderErrorCode.ORDER_STATUS_CONFLICT));
    }
}
