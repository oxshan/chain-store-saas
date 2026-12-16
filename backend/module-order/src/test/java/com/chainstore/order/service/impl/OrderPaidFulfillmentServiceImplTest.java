package com.chainstore.order.service.impl;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.common.notification.NotificationPublisher;
import com.chainstore.common.sms.SmsTemplate;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.api.event.OrderPaidEvent;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class OrderPaidFulfillmentServiceImplTest {

    // 2026-12-16 10:00:00 +08:00
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-16T02:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private final OrderMapper orderMapper = mock(OrderMapper.class);
    private final PickupCodeApi pickupCodeApi = mock(PickupCodeApi.class);
    private final StoreLocationApi storeLocationApi = mock(StoreLocationApi.class);
    private final CustomerApi customerApi = mock(CustomerApi.class);
    private final NotificationPublisher notificationPublisher = mock(NotificationPublisher.class);
    private final TransactionTemplate transactionTemplate = new ImmediateTransactionTemplate();
    private final OrderPaidFulfillmentServiceImpl service = new OrderPaidFulfillmentServiceImpl(
            orderMapper, pickupCodeApi, storeLocationApi, customerApi, notificationPublisher,
            transactionTemplate, clock);

    @BeforeEach
    void setUp() {
        LocationInfo store = new LocationInfo();
        store.setId(201L);
        store.setName("静安旗舰店");
        when(storeLocationApi.findByIds(Set.of(201L))).thenReturn(List.of(store));
    }

    @Test
    void pickupShopOrderMoreThanOneHourAwayCreatesCodeAndBothSms() {
        Order shop = pickupShop(1001L, "ORD202612160001", LocalDate.of(2026, 12, 16),
                LocalTime.of(14, 0), LocalTime.of(15, 0));
        when(orderMapper.selectShopOrdersByPayId(500L)).thenReturn(List.of(shop));
        when(pickupCodeApi.createForOrder(1001L, 201L)).thenReturn(PickupCodeDTO.builder()
                .id(9001L).shopOrderId(1001L).locationId(201L).code("123456789012")
                .status(PickupCodeStatus.UNUSED).build());
        when(customerApi.findNotificationPhone(301L)).thenReturn(Optional.of("13800138000"));

        service.handleOrderPaid(new OrderPaidEvent(10L, 500L, "PAY1", LocalDateTime.now(clock)));

        Map<String, String> expectedParams = Map.of(
                "storeName", "静安旗舰店",
                "pickupTime", "2026-12-16 14:00-15:00",
                "pickupCode", "123456789012");
        verify(pickupCodeApi).createForOrder(1001L, 201L);
        verify(notificationPublisher).publish(
                "pickup-paid:ORD202612160001", "13800138000", SmsTemplate.PICKUP_ORDER_PAID, expectedParams);
        verify(notificationPublisher).publishAt(
                "pickup-remind:ORD202612160001", "13800138000", SmsTemplate.PICKUP_REMINDER, expectedParams,
                LocalDateTime.of(2026, 12, 16, 13, 0));
    }

    @Test
    void pickupShopOrderWithinOneHourSkipsReminderSms() {
        Order shop = pickupShop(1002L, "ORD202612160002", LocalDate.of(2026, 12, 16),
                LocalTime.of(10, 30), LocalTime.of(11, 30));
        when(orderMapper.selectShopOrdersByPayId(501L)).thenReturn(List.of(shop));
        when(pickupCodeApi.createForOrder(1002L, 201L)).thenReturn(PickupCodeDTO.builder()
                .id(9002L).shopOrderId(1002L).locationId(201L).code("987654321098")
                .status(PickupCodeStatus.UNUSED).build());
        when(customerApi.findNotificationPhone(301L)).thenReturn(Optional.of("13800138000"));

        service.handleOrderPaid(new OrderPaidEvent(10L, 501L, "PAY2", LocalDateTime.now(clock)));

        verify(notificationPublisher).publish(
                eq("pickup-paid:ORD202612160002"), eq("13800138000"), eq(SmsTemplate.PICKUP_ORDER_PAID), anyMap());
        verify(notificationPublisher, never()).publishAt(any(), any(), any(), anyMap(), any());
    }

    @Test
    void expressOrNonPaidShopsAreIgnored() {
        Order express = new Order();
        express.setId(1003L);
        express.setLevel(OrderLevel.SHOP);
        express.setFulfillmentType(OrderFulfillmentType.EXPRESS.name());
        express.setStatus(OrderStatus.PAID);

        Order unpaidPickup = pickupShop(1004L, "ORD202612160004", LocalDate.of(2026, 12, 16),
                LocalTime.of(14, 0), LocalTime.of(15, 0));
        unpaidPickup.setStatus(OrderStatus.CREATED);

        when(orderMapper.selectShopOrdersByPayId(502L)).thenReturn(List.of(express, unpaidPickup));

        service.handleOrderPaid(new OrderPaidEvent(10L, 502L, "PAY3", LocalDateTime.now(clock)));

        verifyNoInteractions(pickupCodeApi, notificationPublisher);
    }

    private static Order pickupShop(long id, String orderNo, LocalDate date, LocalTime start, LocalTime end) {
        Order shop = new Order();
        shop.setId(id);
        shop.setOrderNo(orderNo);
        shop.setLevel(OrderLevel.SHOP);
        shop.setFulfillmentType(OrderFulfillmentType.PICKUP.name());
        shop.setStatus(OrderStatus.PAID);
        shop.setLocationId(200L);
        shop.setPickupLocationId(201L);
        shop.setCustomerId(301L);
        shop.setPickupDate(date);
        shop.setPickupSlotStart(start);
        shop.setPickupSlotEnd(end);
        return shop;
    }

    private static final class ImmediateTransactionTemplate extends TransactionTemplate {
        @Override
        public void executeWithoutResult(Consumer<TransactionStatus> action) {
            action.accept(mock(TransactionStatus.class));
        }
    }
}
