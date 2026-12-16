package com.chainstore.order.service.impl;

import static com.chainstore.order.api.dto.OrderStatus.CREATED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.marketing.api.MemberCouponApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.store.api.PickupSlotApi;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

class OrderLifecycleApiImplTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-16T04:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private final OrderMapper orders = mock(OrderMapper.class);
    private final OrderOperateLogMapper logs = mock(OrderOperateLogMapper.class);
    private final StockApi stock = mock(StockApi.class);
    private final PickupSlotApi slots = mock(PickupSlotApi.class);
    private final PickupCodeApi pickupCodes = mock(PickupCodeApi.class);
    private final MemberCouponApi coupons = mock(MemberCouponApi.class);
    private final PointsApi points = mock(PointsApi.class);
    private final OrderLifecycleApiImpl lifecycle = new OrderLifecycleApiImpl(orders, logs, stock, slots, pickupCodes,
            coupons, points, mock(SnowflakeIdGenerator.class), clock, JsonMapper.builder().build());

    @ParameterizedTest
    @CsvSource({"BUYER_CANCEL,SYSTEM,1", "BUYER_CANCEL,CUSTOMER,", "BUYER_CANCEL,CUSTOMER,0",
            "TIMEOUT,SYSTEM,1", "TIMEOUT,CUSTOMER,1", "REFUNDED,SYSTEM,", ",SYSTEM,", "TIMEOUT,,"})
    void rejectsInconsistentIdentityBeforeLookingUpPayment(String reason, String operator, Long id) {
        assertError(() -> lifecycle.cancelUnpaid(1, reason, operator, id), OrderErrorCode.INVALID_CANCEL_REQUEST);
        verifyNoInteractions(orders, logs, stock, slots, coupons, points);
    }

    @Test
    void missingDeadlineDoesNotAuthorizeAutomaticCancellation() {
        when(orders.selectPayOrderByIdForUpdate(1)).thenReturn(order(1, OrderLevel.PAY));
        assertError(() -> lifecycle.cancelUnpaid(1, "TIMEOUT", "SYSTEM", null), OrderErrorCode.ORDER_NOT_EXPIRED);
        verifyNoInteractions(logs, stock, slots, coupons, points);
    }

    @ParameterizedTest
    @CsvSource({"0,1,1,1,1,1", "1,0,1,1,1,1", "1,1,0,1,1,1", "1,1,1,0,1,1", "1,1,1,1,0,1", "1,1,1,1,1,0"})
    void everyWriteMustSucceedBeforeReleasingResources(int itemRows, int itemLogs, int shopRows, int shopLogs,
            int payRows, int payLogs) {
        Order pay = order(1, OrderLevel.PAY);
        pay.setExpiredAt(LocalDateTime.now(clock));
        Order shop = order(2, OrderLevel.SHOP);
        Order item = order(3, OrderLevel.ITEM);
        item.setSkuId(6L);
        when(orders.selectPayOrderByIdForUpdate(1)).thenReturn(pay);
        when(orders.selectShopOrdersByPayId(1)).thenReturn(List.of(shop));
        when(orders.selectItemsByShopId(2, 5)).thenReturn(List.of(item));
        when(orders.updateItemStatus(item, CREATED)).thenReturn(itemRows);
        when(logs.insertItemLog(any(), eq(5L))).thenReturn(itemLogs);
        when(orders.updateShopStatus(shop, CREATED)).thenReturn(shopRows);
        when(logs.insertShopLog(any(), eq(5L))).thenReturn(shopLogs);
        when(orders.updatePayStatus(pay, CREATED)).thenReturn(payRows);
        when(logs.insertPayLog(any())).thenReturn(payLogs);
        assertError(() -> lifecycle.cancelUnpaid(1, "TIMEOUT", "SYSTEM", null), OrderErrorCode.ORDER_STATUS_CONFLICT);
        verifyNoInteractions(stock, slots, coupons, points);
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
        return order;
    }

    private void assertError(Runnable operation, OrderErrorCode expected) {
        assertThatThrownBy(() -> MerchantContext.runAs(9L, operation)).isInstanceOfSatisfying(BizException.class,
                error -> assertThat(error.errorCode()).isEqualTo(expected));
    }
}
