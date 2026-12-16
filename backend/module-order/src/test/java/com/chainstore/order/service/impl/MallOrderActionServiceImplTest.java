package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.dto.MallOrderConfirmReceiveRspDTO;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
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

class MallOrderActionServiceImplTest {

    // 2026-12-16 12:00:00 +08:00
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-16T04:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private final OrderMapper orderMapper = mock(OrderMapper.class);
    private final OrderOperateLogMapper orderOperateLogMapper = mock(OrderOperateLogMapper.class);
    private final MerchantSettingApi merchantSettingApi = mock(MerchantSettingApi.class);
    private final SnowflakeIdGenerator idGenerator = mock(SnowflakeIdGenerator.class);
    private final AtomicLong idSeq = new AtomicLong(60000L);

    private final MallOrderActionServiceImpl service = new MallOrderActionServiceImpl(
            orderMapper, orderOperateLogMapper, merchantSettingApi, idGenerator, clock);

    @BeforeEach
    void setUp() {
        when(idGenerator.nextId()).thenAnswer(inv -> idSeq.incrementAndGet());
        // afterSaleDays = 7
        when(merchantSettingApi.currentReadOnly()).thenReturn(new MerchantSettings(
                15, 7, 1, 100, 50, 7, 0, 3, true, true, InventoryMode.PER_STORE, true));
    }

    @Test
    void confirmReceiveAdvancesShopItemAndPayWithAfterSaleDays() {
        Order shop = shopOrder(1001L, 9001L, 301L, OrderStatus.SHIPPED, true);
        Order item = itemOrder(2001L, 1001L, 9001L, OrderStatus.SHIPPED);
        Order pay = payOrder(9001L, 301L, OrderStatus.SHIPPED);

        when(orderMapper.selectShopOrderByIdForUpdate(1001L)).thenReturn(shop);
        when(orderMapper.selectItemsByShopIdForUpdate(1001L, 201L)).thenReturn(List.of(item));
        when(orderMapper.updateItemFulfillment(any(), eq(OrderStatus.SHIPPED))).thenReturn(1);
        when(orderOperateLogMapper.insertItemLog(any(), eq(201L))).thenReturn(1);
        when(orderMapper.updateShopFulfillment(any(), eq(OrderStatus.SHIPPED))).thenReturn(1);
        when(orderOperateLogMapper.insertShopLog(any(), eq(201L))).thenReturn(1);
        when(orderMapper.selectPayOrderByIdForUpdate(9001L)).thenReturn(pay);
        when(orderMapper.selectShopOrdersByPayId(9001L)).thenReturn(List.of(shop));
        when(orderMapper.updatePayFulfillment(any(), eq(OrderStatus.SHIPPED))).thenReturn(1);
        when(orderOperateLogMapper.insertPayLog(any())).thenReturn(1);

        MallOrderConfirmReceiveRspDTO rsp = service.confirmReceive(1001L, 301L);
        LocalDateTime expectedNow = LocalDateTime.of(2026, 12, 16, 12, 0);
        assertThat(rsp.getStatus()).isEqualTo(OrderStatus.RECEIVED);
        assertThat(rsp.getReceiveType()).isEqualTo("BUYER");
        assertThat(rsp.getReceiveTime()).isEqualTo(expectedNow);
        assertThat(rsp.getExpiredAt()).isEqualTo(expectedNow.plusDays(7));
        assertThat(pay.getStatus()).isEqualTo(OrderStatus.RECEIVED);
        assertThat(pay.getExpiredAt()).isEqualTo(expectedNow.plusDays(7));
    }

    @Test
    void confirmReceiveRejectsNonShippedOrOtherCustomer() {
        Order paidShop = shopOrder(1002L, 9002L, 301L, OrderStatus.PAID, true);
        when(orderMapper.selectShopOrderByIdForUpdate(1002L)).thenReturn(paidShop);
        assertThatThrownBy(() -> service.confirmReceive(1002L, 301L))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(OrderErrorCode.ORDER_NOT_RECEIVABLE);

        assertThatThrownBy(() -> service.confirmReceive(1002L, 999L))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(OrderErrorCode.ORDER_NOT_FOUND);
    }

    @Test
    void softDeleteAllowsTerminalStatesAndIsIdempotent() {
        for (OrderStatus terminal : List.of(OrderStatus.COMPLETED, OrderStatus.CANCELED, OrderStatus.CLOSED)) {
            Order shop = shopOrder(1010L, 9010L, 301L, terminal, true);
            when(orderMapper.selectShopOrderByIdForUpdate(1010L)).thenReturn(shop);
            when(orderMapper.updateShopVisible(any())).thenReturn(1);
            when(orderOperateLogMapper.insertShopLog(any(), eq(201L))).thenReturn(1);

            service.softDelete(1010L, 301L);
            assertThat(shop.getVisible()).isFalse();
        }

        // 已隐藏重复删除幂等返回，不报错不更新
        Order hidden = shopOrder(1011L, 9011L, 301L, OrderStatus.COMPLETED, false);
        when(orderMapper.selectShopOrderByIdForUpdate(1011L)).thenReturn(hidden);
        service.softDelete(1011L, 301L);
        verify(orderMapper, never()).updateShopVisible(eq(hidden));
    }

    @Test
    void softDeleteRejectsNonTerminalStatesAndOtherCustomer() {
        for (OrderStatus nonTerminal : List.of(
                OrderStatus.CREATED, OrderStatus.PAID, OrderStatus.SHIPPED, OrderStatus.RECEIVED)) {
            Order shop = shopOrder(1020L, 9020L, 301L, nonTerminal, true);
            when(orderMapper.selectShopOrderByIdForUpdate(1020L)).thenReturn(shop);

            assertThatThrownBy(() -> service.softDelete(1020L, 301L))
                    .isInstanceOf(BizException.class)
                    .extracting(e -> ((BizException) e).errorCode())
                    .isEqualTo(OrderErrorCode.ORDER_NOT_DELETABLE);
        }

        Order other = shopOrder(1021L, 9021L, 999L, OrderStatus.COMPLETED, true);
        when(orderMapper.selectShopOrderByIdForUpdate(1021L)).thenReturn(other);
        assertThatThrownBy(() -> service.softDelete(1021L, 301L))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(OrderErrorCode.ORDER_NOT_FOUND);
    }

    private Order shopOrder(long id, long payId, long customerId, OrderStatus status, boolean visible) {
        Order shop = new Order();
        shop.setId(id);
        shop.setOrderNo("SO" + id);
        shop.setLevel(OrderLevel.SHOP);
        shop.setParentOrderId(payId);
        shop.setPayOrderId(payId);
        shop.setCustomerId(customerId);
        shop.setLocationId(201L);
        shop.setStatus(status);
        shop.setVisible(visible);
        shop.setVersion(0);
        return shop;
    }

    private Order itemOrder(long id, long shopId, long payId, OrderStatus status) {
        Order item = new Order();
        item.setId(id);
        item.setOrderNo("IO" + id);
        item.setLevel(OrderLevel.ITEM);
        item.setParentOrderId(shopId);
        item.setPayOrderId(payId);
        item.setLocationId(201L);
        item.setStatus(status);
        item.setVersion(0);
        return item;
    }

    private Order payOrder(long id, long customerId, OrderStatus status) {
        Order pay = new Order();
        pay.setId(id);
        pay.setOrderNo("PO" + id);
        pay.setLevel(OrderLevel.PAY);
        pay.setCustomerId(customerId);
        pay.setStatus(status);
        pay.setVersion(0);
        return pay;
    }
}
