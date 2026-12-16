package com.chainstore.order.service.impl;

import static com.chainstore.order.api.dto.OrderStatus.PAID;
import static com.chainstore.order.api.dto.OrderStatus.RECEIVED;
import static com.chainstore.order.api.dto.OrderStatus.SHIPPED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.order.convert.OrderTimerConvert;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantSettingApi;
import com.chainstore.platform.api.MerchantSettings;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class OrderAutoConfirmServiceImplTest {

    // 2026-12-16 12:00:00 +08:00
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-16T04:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private final LocalDateTime now = LocalDateTime.now(clock);
    private final OrderMapper orderMapper = mock(OrderMapper.class);
    private final OrderOperateLogMapper logMapper = mock(OrderOperateLogMapper.class);
    private final ShipmentApi shipmentApi = mock(ShipmentApi.class);
    private final MerchantSettingApi settingApi = mock(MerchantSettingApi.class);
    private final SnowflakeIdGenerator idGenerator = mock(SnowflakeIdGenerator.class);
    private final AtomicLong seq = new AtomicLong(5000L);

    private final OrderAutoConfirmServiceImpl service = new OrderAutoConfirmServiceImpl(
            orderMapper, logMapper, shipmentApi, settingApi, idGenerator, clock);

    @BeforeEach
    void setUp() {
        when(idGenerator.nextId()).thenAnswer(inv -> seq.incrementAndGet());
        when(settingApi.currentReadOnly()).thenReturn(new MerchantSettings(
                15, 7, 1, 100, 50, 7, 0, 3, true, true, InventoryMode.PER_STORE, true));
    }

    @Test
    void autoConfirmReturnsFalseWhenNotShippedOrNotExpired() {
        Order notFound = null;
        when(orderMapper.selectShopOrderByIdForUpdate(100L)).thenReturn(notFound);
        assertThat(MerchantContext.callAs(1L, () -> service.autoConfirmIfExpired(100L))).isFalse();

        Order paidShop = shopOrder(101L, 50L, PAID, now.minusMinutes(1), null);
        when(orderMapper.selectShopOrderByIdForUpdate(101L)).thenReturn(paidShop);
        assertThat(MerchantContext.callAs(1L, () -> service.autoConfirmIfExpired(101L))).isFalse();

        Order notExpired = shopOrder(102L, 50L, SHIPPED, now.plusSeconds(1), null);
        when(orderMapper.selectShopOrderByIdForUpdate(102L)).thenReturn(notExpired);
        assertThat(MerchantContext.callAs(1L, () -> service.autoConfirmIfExpired(102L))).isFalse();

        verify(orderMapper, never()).updateShopFulfillment(any(), any());
    }

    @Test
    void autoConfirmMarksAutoTimeoutAndSyncsPayOrder() {
        Order shop = shopOrder(200L, 50L, SHIPPED, now, null);
        Order item = itemOrder(201L, 200L, 50L, SHIPPED);
        Order pay = payOrder(50L, SHIPPED);

        when(orderMapper.selectShopOrderByIdForUpdate(200L)).thenReturn(shop);
        when(orderMapper.selectItemsByShopIdForUpdate(200L, 10L)).thenReturn(List.of(item));
        when(orderMapper.updateItemFulfillment(item, SHIPPED)).thenReturn(1);
        when(logMapper.insertItemLog(any(), eq(10L))).thenReturn(1);
        when(orderMapper.updateShopFulfillment(shop, SHIPPED)).thenReturn(1);
        when(logMapper.insertShopLog(any(), eq(10L))).thenReturn(1);
        when(orderMapper.selectPayOrderByIdForUpdate(50L)).thenReturn(pay);
        when(orderMapper.selectShopOrdersByPayId(50L)).thenReturn(List.of(shop));
        when(orderMapper.updatePayFulfillment(pay, SHIPPED)).thenReturn(1);
        when(logMapper.insertPayLog(any())).thenReturn(1);

        boolean changed = MerchantContext.callAs(1L, () -> service.autoConfirmIfExpired(200L));

        assertThat(changed).isTrue();
        assertThat(item.getStatus()).isEqualTo(RECEIVED);
        assertThat(item.getReceiveType()).isEqualTo(OrderTimerConvert.RECEIVE_TYPE_AUTO_TIMEOUT);
        assertThat(shop.getStatus()).isEqualTo(RECEIVED);
        assertThat(shop.getStatusEx()).isNull();
        assertThat(shop.getReceiveType()).isEqualTo(OrderTimerConvert.RECEIVE_TYPE_AUTO_TIMEOUT);
        assertThat(shop.getReceiveTime()).isEqualTo(now);
        assertThat(shop.getExpiredAt()).isEqualTo(now.plusDays(7));
        assertThat(pay.getStatus()).isEqualTo(RECEIVED);
        assertThat(pay.getExpiredAt()).isEqualTo(now.plusDays(7));

        ArgumentCaptor<OrderOperateLog> logCaptor = ArgumentCaptor.forClass(OrderOperateLog.class);
        verify(logMapper).insertShopLog(logCaptor.capture(), eq(10L));
        assertThat(logCaptor.getValue().getOperatorType()).isEqualTo("SYSTEM");
        assertThat(logCaptor.getValue().getOperatorId()).isNull();
    }

    @Test
    void autoConfirmMarksExpressSignedAndClearsStatusExWhenPreviouslyShortened() {
        Order shop = shopOrder(300L, 60L, SHIPPED, now.minusMinutes(1), OrderTimerConvert.STATUS_EX_SIGNED_AUTO_CONFIRM);
        Order item = itemOrder(301L, 300L, 60L, SHIPPED);
        Order otherUnshippedShop = shopOrder(302L, 60L, PAID, null, null);
        Order pay = payOrder(60L, PAID);

        when(orderMapper.selectShopOrderByIdForUpdate(300L)).thenReturn(shop);
        when(orderMapper.selectItemsByShopIdForUpdate(300L, 10L)).thenReturn(List.of(item));
        when(orderMapper.updateItemFulfillment(item, SHIPPED)).thenReturn(1);
        when(logMapper.insertItemLog(any(), eq(10L))).thenReturn(1);
        when(orderMapper.updateShopFulfillment(shop, SHIPPED)).thenReturn(1);
        when(logMapper.insertShopLog(any(), eq(10L))).thenReturn(1);
        when(orderMapper.selectPayOrderByIdForUpdate(60L)).thenReturn(pay);
        when(orderMapper.selectShopOrdersByPayId(60L)).thenReturn(List.of(shop, otherUnshippedShop));

        boolean changed = MerchantContext.callAs(1L, () -> service.autoConfirmIfExpired(300L));

        assertThat(changed).isTrue();
        assertThat(shop.getStatus()).isEqualTo(RECEIVED);
        assertThat(shop.getStatusEx()).isNull();
        assertThat(shop.getReceiveType()).isEqualTo(OrderTimerConvert.RECEIVE_TYPE_EXPRESS_SIGNED);
        assertThat(pay.getStatus()).isEqualTo(PAID);
        verify(orderMapper, never()).updatePayFulfillment(any(), any());
    }

    @Test
    void shortenConfirmDeadlineSkipsWhenPartiallyShippedOrNotAllDeliverySigned() {
        // 部分发货时店铺单仍为 PAID，不应缩短
        Order partialShop = shopOrder(400L, 70L, PAID, null, null);
        when(orderMapper.selectShopOrderByIdForUpdate(400L)).thenReturn(partialShop);
        assertThat(MerchantContext.callAs(1L, () -> service.shortenConfirmDeadlineOnAllSigned(400L))).isFalse();

        // 双包裹仅签收一个，不应缩短
        Order shippedShop = shopOrder(401L, 70L, SHIPPED, now.plusDays(7), null);
        when(orderMapper.selectShopOrderByIdForUpdate(401L)).thenReturn(shippedShop);
        when(shipmentApi.listByShopOrderId(401L)).thenReturn(List.of(
                ShipmentDTO.builder().id(1L).shipmentType(ShipmentType.DELIVERY).signedAt(now.minusHours(2)).build(),
                ShipmentDTO.builder().id(2L).shipmentType(ShipmentType.DELIVERY).signedAt(null).build()));
        assertThat(MerchantContext.callAs(1L, () -> service.shortenConfirmDeadlineOnAllSigned(401L))).isFalse();

        verify(orderMapper, never()).updateShopFulfillment(any(), any());
    }

    @Test
    void shortenConfirmDeadlineUsesMaxSignedAtAndIsIdempotent() {
        Order shop = shopOrder(500L, 80L, SHIPPED, now.plusDays(7), null);
        LocalDateTime signed1 = now.minusHours(5);
        LocalDateTime signed2 = now.minusHours(1);
        when(orderMapper.selectShopOrderByIdForUpdate(500L)).thenReturn(shop);
        when(shipmentApi.listByShopOrderId(500L)).thenReturn(List.of(
                ShipmentDTO.builder().id(1L).shipmentType(ShipmentType.DELIVERY).signedAt(signed1).build(),
                ShipmentDTO.builder().id(2L).shipmentType(ShipmentType.DELIVERY).signedAt(signed2).build(),
                ShipmentDTO.builder().id(3L).shipmentType(ShipmentType.RETURN).signedAt(null).build()));
        when(orderMapper.updateShopFulfillment(shop, SHIPPED)).thenReturn(1);
        when(logMapper.insertShopLog(any(), eq(10L))).thenReturn(1);

        boolean first = MerchantContext.callAs(1L, () -> service.shortenConfirmDeadlineOnAllSigned(500L));
        assertThat(first).isTrue();
        assertThat(shop.getExpiredAt()).isEqualTo(signed2.plusDays(3));
        assertThat(shop.getStatusEx()).isEqualTo(OrderTimerConvert.STATUS_EX_SIGNED_AUTO_CONFIRM);

        // 重复触发时 candidate == 当前 expiredAt，应幂等返回 false
        boolean second = MerchantContext.callAs(1L, () -> service.shortenConfirmDeadlineOnAllSigned(500L));
        assertThat(second).isFalse();
    }

    private static Order payOrder(long id, com.chainstore.order.api.dto.OrderStatus status) {
        Order order = new Order();
        order.setId(id);
        order.setLevel(OrderLevel.PAY);
        order.setStatus(status);
        order.setVersion(0);
        return order;
    }

    private static Order shopOrder(
            long id, long payId, com.chainstore.order.api.dto.OrderStatus status,
            LocalDateTime expiredAt, String statusEx) {
        Order order = new Order();
        order.setId(id);
        order.setLevel(OrderLevel.SHOP);
        order.setParentOrderId(payId);
        order.setPayOrderId(payId);
        order.setLocationId(10L);
        order.setFulfillmentType(OrderFulfillmentType.EXPRESS.name());
        order.setStatus(status);
        order.setStatusEx(statusEx);
        order.setExpiredAt(expiredAt);
        order.setVersion(0);
        return order;
    }

    private static Order itemOrder(long id, long shopId, long payId, com.chainstore.order.api.dto.OrderStatus status) {
        Order order = new Order();
        order.setId(id);
        order.setLevel(OrderLevel.ITEM);
        order.setParentOrderId(shopId);
        order.setPayOrderId(payId);
        order.setLocationId(10L);
        order.setStatus(status);
        order.setVersion(0);
        return order;
    }
}
