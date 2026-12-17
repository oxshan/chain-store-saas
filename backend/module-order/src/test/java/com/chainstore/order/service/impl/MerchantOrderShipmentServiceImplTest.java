package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.notification.NotificationPublisher;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.sms.SmsTemplate;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemDTO;
import com.chainstore.fulfillment.api.event.ShipmentCreatedEvent;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.FulfillmentQuantitiesBO;
import com.chainstore.order.dto.OrderShipmentCreateReqDTO;
import com.chainstore.order.dto.OrderShipmentItemReqDTO;
import com.chainstore.order.dto.OrderShipmentRspDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.OrderAddressMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.model.OrderAddress;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantSettingApi;
import com.chainstore.platform.api.MerchantSettings;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MerchantOrderShipmentServiceImplTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-16T04:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private final OrderMapper orderMapper = mock(OrderMapper.class);
    private final OrderAddressMapper orderAddressMapper = mock(OrderAddressMapper.class);
    private final OrderOperateLogMapper orderOperateLogMapper = mock(OrderOperateLogMapper.class);
    private final ShipmentApi shipmentApi = mock(ShipmentApi.class);
    private final MerchantSettingApi merchantSettingApi = mock(MerchantSettingApi.class);
    private final CustomerApi customerApi = mock(CustomerApi.class);
    private final MqOutbox mqOutbox = mock(MqOutbox.class);
    private final NotificationPublisher notificationPublisher = mock(NotificationPublisher.class);
    private final SnowflakeIdGenerator idGenerator = mock(SnowflakeIdGenerator.class);
    private final AtomicLong idSeq = new AtomicLong(20000L);

    private final OrderAfterSaleService afterSales = mock(OrderAfterSaleService.class);
    private final MerchantOrderShipmentServiceImpl service = new MerchantOrderShipmentServiceImpl(
            orderMapper, orderAddressMapper, orderOperateLogMapper, shipmentApi,
            merchantSettingApi, customerApi, mqOutbox, notificationPublisher, idGenerator, clock,
            afterSales);

    @BeforeEach
    void setUp() {
        when(afterSales.lockFulfillmentQuantities(any(), any(), any()))
                .thenReturn(new FulfillmentQuantitiesBO(Map.of(), Map.of()));
        when(idGenerator.nextId()).thenAnswer(inv -> idSeq.incrementAndGet());
        when(merchantSettingApi.currentReadOnly()).thenReturn(new MerchantSettings(
                15, 7, 1, 100, 50, 7, 0, 3, true, true, InventoryMode.PER_STORE, true));
        OrderAddress shipTo = new OrderAddress();
        shipTo.setAddressType("SHIP_TO");
        shipTo.setPhone("13900139000");
        when(orderAddressMapper.selectShopAddresses(100L, 201L)).thenReturn(List.of(shipTo));
    }

    @AfterEach
    void tearDown() {
        StaffContext.clear();
    }

    @Test
    void partialShipmentThenSecondShipmentCompletesOrderAndSetsAutoConfirmDeadline() {
        StaffContext.set(new StaffAccess(10L, 10L, "STORE_MANAGER", false, Set.of(201L), Set.of("order:manage")));
        LocalDateTime now = LocalDateTime.now(clock);
        Order shop = expressShop(100L, 50L, 201L);
        Order item = expressItem(101L, 100L, 50L, 201L, 3);
        Order pay = new Order();
        pay.setId(50L);
        pay.setLevel(OrderLevel.PAY);
        pay.setStatus(OrderStatus.PAID);
        pay.setVersion(1);

        when(orderMapper.selectShopOrderByIdForUpdate(100L)).thenReturn(shop);
        when(orderMapper.selectItemsByShopIdForUpdate(100L, 201L)).thenReturn(List.of(item));
        when(orderMapper.updateItemFulfillment(item, OrderStatus.PAID)).thenReturn(1);
        when(orderMapper.updateShopFulfillment(shop, OrderStatus.PAID)).thenReturn(1);
        when(orderMapper.selectPayOrderByIdForUpdate(50L)).thenReturn(pay);
        when(orderMapper.selectShopOrdersByPayId(50L)).thenReturn(List.of(shop));
        when(orderMapper.updatePayFulfillment(pay, OrderStatus.PAID)).thenReturn(1);
        when(orderOperateLogMapper.insertItemLog(any(), eq(201L))).thenReturn(1);
        when(orderOperateLogMapper.insertShopLog(any(), eq(201L))).thenReturn(1);
        when(orderOperateLogMapper.insertPayLog(any())).thenReturn(1);

        // 第一次发 1 件（共 3 件）→ PARTIAL_SHIPPED
        when(shipmentApi.sumShippedQtyByShopOrderId(100L)).thenReturn(Map.of());
        when(shipmentApi.createDeliveryShipment(any())).thenReturn(ShipmentDTO.builder()
                .id(8001L).shopOrderId(100L).shipmentType(ShipmentType.DELIVERY).packageSeq(1)
                .companyCode("SF").companyName("顺丰速运").waybillNo("SF001").shippedBy(10L).shippedAt(now)
                .items(List.of(ShipmentItemDTO.builder().id(9001L).shipmentId(8001L).itemOrderId(101L).quantity(1).build()))
                .build());

        OrderShipmentRspDTO first = MerchantContext.callAs(1L, () -> service.createShipment(100L,
                new OrderShipmentCreateReqDTO("SF", "SF001", List.of(new OrderShipmentItemReqDTO(101L, 1)))));

        assertThat(first.isAllShipped()).isFalse();
        assertThat(first.getOrderStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(first.getStatusEx()).isEqualTo("PARTIAL_SHIPPED");
        assertThat(shop.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(shop.getStatusEx()).isEqualTo("PARTIAL_SHIPPED");
        assertThat(item.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(item.getStatusEx()).isEqualTo("PARTIAL_SHIPPED");

        // 第二次发剩余 2 件 → SHIPPED + expiredAt = now + 7d
        when(shipmentApi.sumShippedQtyByShopOrderId(100L)).thenReturn(Map.of(101L, 1));
        when(shipmentApi.createDeliveryShipment(any())).thenReturn(ShipmentDTO.builder()
                .id(8002L).shopOrderId(100L).shipmentType(ShipmentType.DELIVERY).packageSeq(2)
                .companyCode("YTO").companyName("圆通速递").waybillNo("YTO002").shippedBy(10L).shippedAt(now)
                .items(List.of(ShipmentItemDTO.builder().id(9002L).shipmentId(8002L).itemOrderId(101L).quantity(2).build()))
                .build());

        OrderShipmentRspDTO second = MerchantContext.callAs(1L, () -> service.createShipment(100L,
                new OrderShipmentCreateReqDTO("YTO", "YTO002", List.of(new OrderShipmentItemReqDTO(101L, 2)))));

        assertThat(second.isAllShipped()).isTrue();
        assertThat(second.getOrderStatus()).isEqualTo(OrderStatus.SHIPPED);
        assertThat(second.getStatusEx()).isNull();
        assertThat(shop.getStatus()).isEqualTo(OrderStatus.SHIPPED);
        assertThat(shop.getExpiredAt()).isEqualTo(now.plusDays(7));
        assertThat(pay.getStatus()).isEqualTo(OrderStatus.SHIPPED);

        verify(mqOutbox).publish(eq(ShipmentCreatedEvent.TOPIC), eq(null), eq("shipment-created:8001"), any());
        verify(mqOutbox).publish(eq(ShipmentCreatedEvent.TOPIC), eq(null), eq("shipment-created:8002"), any());
        verify(notificationPublisher).publish(
                "express-shipped:8001", "13900139000", SmsTemplate.EXPRESS_SHIPPED,
                Map.of("companyName", "顺丰速运", "waybillNo", "SF001"));
        verify(notificationPublisher).publish(
                "express-shipped:8002", "13900139000", SmsTemplate.EXPRESS_SHIPPED,
                Map.of("companyName", "圆通速递", "waybillNo", "YTO002"));
    }

    @Test
    void rejectsOverShipmentIncludingDuplicateItemsAndCrossStoreStaff() {
        StaffContext.set(new StaffAccess(10L, 10L, "STORE_MANAGER", false, Set.of(201L), Set.of("order:manage")));
        Order shop = expressShop(100L, 50L, 201L);
        Order item = expressItem(101L, 100L, 50L, 201L, 3);
        when(orderMapper.selectShopOrderByIdForUpdate(100L)).thenReturn(shop);
        when(orderMapper.selectItemsByShopIdForUpdate(100L, 201L)).thenReturn(List.of(item));
        when(shipmentApi.sumShippedQtyByShopOrderId(100L)).thenReturn(Map.of(101L, 2));

        // 剩余 1 件，拆成两条重复 itemOrderId 共发 2 件应被拒绝
        OrderShipmentCreateReqDTO duplicateOver = new OrderShipmentCreateReqDTO("SF", "SF999",
                List.of(new OrderShipmentItemReqDTO(101L, 1), new OrderShipmentItemReqDTO(101L, 1)));
        assertThatThrownBy(() -> MerchantContext.callAs(1L, () -> service.createShipment(100L, duplicateOver)))
                .isInstanceOfSatisfying(BizException.class,
                        ex -> assertThat(ex.errorCode()).isEqualTo(OrderErrorCode.SHIPMENT_QUANTITY_EXCEEDED));

        // 不属于该店铺单的 itemOrderId
        OrderShipmentCreateReqDTO invalidItem = new OrderShipmentCreateReqDTO("SF", "SF998",
                List.of(new OrderShipmentItemReqDTO(999L, 1)));
        assertThatThrownBy(() -> MerchantContext.callAs(1L, () -> service.createShipment(100L, invalidItem)))
                .isInstanceOfSatisfying(BizException.class,
                        ex -> assertThat(ex.errorCode()).isEqualTo(OrderErrorCode.SHIPMENT_ITEM_INVALID));

        // 跨门店员工被拒绝 403
        StaffContext.set(new StaffAccess(11L, 11L, "STORE_MANAGER", false, Set.of(999L), Set.of("order:manage")));
        OrderShipmentCreateReqDTO validReq = new OrderShipmentCreateReqDTO("SF", "SF997",
                List.of(new OrderShipmentItemReqDTO(101L, 1)));
        assertThatThrownBy(() -> MerchantContext.callAs(1L, () -> service.createShipment(100L, validReq)))
                .isInstanceOfSatisfying(BizException.class,
                        ex -> assertThat(ex.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
    }

    private static Order expressShop(long id, long payId, long locationId) {
        Order shop = new Order();
        shop.setId(id);
        shop.setOrderNo("SHOP" + id);
        shop.setLevel(OrderLevel.SHOP);
        shop.setParentOrderId(payId);
        shop.setPayOrderId(payId);
        shop.setLocationId(locationId);
        shop.setFulfillmentType(OrderFulfillmentType.EXPRESS.name());
        shop.setStatus(OrderStatus.PAID);
        shop.setCustomerId(301L);
        shop.setVersion(1);
        return shop;
    }

    private static Order expressItem(long id, long shopId, long payId, long locationId, int qty) {
        Order item = new Order();
        item.setId(id);
        item.setLevel(OrderLevel.ITEM);
        item.setParentOrderId(shopId);
        item.setPayOrderId(payId);
        item.setLocationId(locationId);
        item.setFulfillmentType(OrderFulfillmentType.EXPRESS.name());
        item.setStatus(OrderStatus.PAID);
        item.setQuantity(qty);
        item.setVersion(1);
        return item;
    }
}
