package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.AfterSaleRefundGateway;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.AfterSaleReceiptMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.ExpressRefundService;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundCloseService;
import com.chainstore.order.service.RefundCouponService;
import com.chainstore.order.service.RefundEarnedPointsService;
import com.chainstore.order.service.RefundNotificationService;
import com.chainstore.order.service.RefundPickupService;
import com.chainstore.order.service.RefundStockService;
import com.chainstore.order.service.RefundUsedPointsService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

class AfterSaleRefundSettlementServiceImplTest {

    private static final long MERCHANT = 10L;
    private static final long PAY_ID = 100L;
    private static final long SHOP_ID = 200L;
    private static final long OTHER_SHOP_ID = 150L;
    private static final long LOCATION_ID = 30L;
    private static final long CUSTOMER_ID = 40L;
    private static final long MEMBER_ID = 50L;
    private static final long SALE_ID = 600L;
    private static final String REFUND_NO = "RF202612190001";
    private static final LocalDateTime REFUNDED_AT = LocalDateTime.of(2026, 12, 19, 10, 0);

    private final OrderMapper orders = mock(OrderMapper.class);
    private final AfterSaleMapper sales = mock(AfterSaleMapper.class);
    private final AfterSaleReceiptMapper receipts = mock(AfterSaleReceiptMapper.class);
    private final OrderAfterSaleService reviews = mock(OrderAfterSaleService.class);
    private final RefundStockService stock = mock(RefundStockService.class);
    private final RefundUsedPointsService usedPoints = mock(RefundUsedPointsService.class);
    private final RefundEarnedPointsService earnedPoints = mock(RefundEarnedPointsService.class);
    private final RefundCouponService coupons = mock(RefundCouponService.class);
    private final RefundPickupService pickup = mock(RefundPickupService.class);
    private final ExpressRefundService express = mock(ExpressRefundService.class);
    private final RefundNotificationService notifications = mock(RefundNotificationService.class);
    private final RefundCloseService closing = mock(RefundCloseService.class);
    private final OrderOperateLogMapper logs = mock(OrderOperateLogMapper.class);
    private final AfterSaleRefundGateway refundGateway = mock(AfterSaleRefundGateway.class);
    private final SnowflakeIdGenerator ids = mock(SnowflakeIdGenerator.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-19T02:00:00Z"), ZoneOffset.ofHours(8));
    private final JsonMapper json = JsonMapper.builder().build();

    private final AfterSaleRefundSettlementServiceImpl service = new AfterSaleRefundSettlementServiceImpl(
            orders, sales, receipts, reviews, stock, usedPoints, earnedPoints, coupons,
            pickup, express, notifications, closing, logs, refundGateway, ids, clock, json);

    @Test
    void positiveRefundLocksShopsInAscendingOrderVerifiesGatewayAndRunsAllSideEffectsInOrder() {
        Order located = shopOrder(SHOP_ID, 60L, "PICKUP", OrderStatus.PAID);
        Order otherShop = shopOrder(OTHER_SHOP_ID, 40L, "PICKUP", OrderStatus.PAID);
        Order pay = payOrder(100L);
        AfterSale sale = sale(AfterSaleStatus.REFUNDING, 60L, null);

        when(receipts.findShop(SALE_ID)).thenReturn(located);
        // 刻意倒序返回候选 SHOP，验证严格按 SHOP ID 升序加锁。
        when(orders.selectShopOrdersByPayId(PAY_ID)).thenReturn(List.of(located, otherShop));
        when(orders.selectShopOrderByIdForUpdate(OTHER_SHOP_ID)).thenReturn(otherShop);
        when(orders.selectShopOrderByIdForUpdate(SHOP_ID)).thenReturn(located);
        when(orders.selectPayOrderByIdForUpdate(PAY_ID)).thenReturn(pay);
        when(sales.selectForUpdate(SALE_ID, SHOP_ID, LOCATION_ID)).thenReturn(sale);
        when(refundGateway.findRefundedAt(REFUND_NO, PAY_ID, SALE_ID, 60L)).thenReturn(Optional.of(REFUNDED_AT));
        when(sales.markRefunded(SALE_ID, SHOP_ID, LOCATION_ID, REFUNDED_AT, null)).thenReturn(1);
        when(ids.nextId()).thenReturn(999L);
        when(logs.insertShopLog(any(), eq(LOCATION_ID))).thenReturn(1);

        boolean first = MerchantContext.callAs(MERCHANT,
                () -> service.onRefundSucceeded(PAY_ID, SALE_ID, REFUND_NO, 60L));

        assertThat(first).isTrue();
        InOrder order = inOrder(orders, sales, refundGateway, reviews, stock, usedPoints,
                earnedPoints, coupons, pickup, notifications, logs, closing);
        order.verify(orders).selectShopOrderByIdForUpdate(OTHER_SHOP_ID);
        order.verify(orders).selectShopOrderByIdForUpdate(SHOP_ID);
        order.verify(orders).selectPayOrderByIdForUpdate(PAY_ID);
        order.verify(sales).selectForUpdate(SALE_ID, SHOP_ID, LOCATION_ID);
        order.verify(refundGateway).findRefundedAt(REFUND_NO, PAY_ID, SALE_ID, 60L);
        order.verify(reviews).lockAndReview(SHOP_ID, LOCATION_ID, CUSTOMER_ID);
        order.verify(sales).markRefunded(SALE_ID, SHOP_ID, LOCATION_ID, REFUNDED_AT, null);
        order.verify(reviews).synchronize(SHOP_ID, LOCATION_ID, CUSTOMER_ID);
        order.verify(stock).restore(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID);
        order.verify(usedPoints).restore(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID);
        order.verify(earnedPoints).revoke(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID);
        order.verify(coupons).returnIfFullyRefunded(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID);
        order.verify(pickup).releaseIfFullyRefunded(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID);
        order.verify(notifications).publishSucceeded(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID);
        order.verify(logs).insertShopLog(any(), eq(LOCATION_ID));
        order.verify(closing).closeIfFullyRefunded(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID);
        verifyNoInteractions(express);
    }

    @Test
    void rejectsWhenGatewayCannotVerifyPaymentSuccessOrAmountMismatches() {
        Order shop = shopOrder(SHOP_ID, 100L, "EXPRESS", OrderStatus.PAID);
        Order pay = payOrder(100L);
        AfterSale sale = sale(AfterSaleStatus.REFUNDING, 50L, null);

        when(receipts.findShop(SALE_ID)).thenReturn(shop);
        when(orders.selectShopOrdersByPayId(PAY_ID)).thenReturn(List.of(shop));
        when(orders.selectShopOrderByIdForUpdate(SHOP_ID)).thenReturn(shop);
        when(orders.selectPayOrderByIdForUpdate(PAY_ID)).thenReturn(pay);
        when(sales.selectForUpdate(SALE_ID, SHOP_ID, LOCATION_ID)).thenReturn(sale);
        when(refundGateway.findRefundedAt(REFUND_NO, PAY_ID, SALE_ID, 50L)).thenReturn(Optional.empty());

        MerchantContext.runAs(MERCHANT, () -> {
            reject(ORDER_STATUS_CONFLICT, () -> service.onRefundSucceeded(PAY_ID, SALE_ID, REFUND_NO, 50L));
            reject(ORDER_STATUS_CONFLICT, () -> service.onRefundSucceeded(PAY_ID, SALE_ID, REFUND_NO, 51L));
            reject(ORDER_STATUS_CONFLICT, () -> service.onRefundSucceeded(PAY_ID, SALE_ID, " ", 50L));
            reject(ORDER_STATUS_CONFLICT, () -> service.onRefundSucceeded(PAY_ID, SALE_ID, REFUND_NO, 0L));
            reject(ORDER_NOT_FOUND, () -> service.onRefundSucceeded(0L, SALE_ID, REFUND_NO, 50L));
        });
        verify(sales, never()).markRefunded(any(Long.class), any(Long.class), any(Long.class), any(), any());
        verifyNoInteractions(stock, usedPoints, earnedPoints, coupons, pickup, express, notifications, closing);
    }

    @Test
    void replayOfAlreadyRefundedSaleReturnsFalseWithoutReRunningSideEffectsOrSms() {
        Order shop = shopOrder(SHOP_ID, 100L, "EXPRESS", OrderStatus.CLOSED);
        Order pay = payOrder(100L);
        AfterSale sale = sale(AfterSaleStatus.REFUNDED, 100L, REFUNDED_AT);

        when(receipts.findShop(SALE_ID)).thenReturn(shop);
        when(orders.selectShopOrdersByPayId(PAY_ID)).thenReturn(List.of(shop));
        when(orders.selectShopOrderByIdForUpdate(SHOP_ID)).thenReturn(shop);
        when(orders.selectPayOrderByIdForUpdate(PAY_ID)).thenReturn(pay);
        when(sales.selectForUpdate(SALE_ID, SHOP_ID, LOCATION_ID)).thenReturn(sale);
        when(refundGateway.findRefundedAt(REFUND_NO, PAY_ID, SALE_ID, 100L)).thenReturn(Optional.of(REFUNDED_AT));

        boolean first = MerchantContext.callAs(MERCHANT,
                () -> service.onRefundSucceeded(PAY_ID, SALE_ID, REFUND_NO, 100L));

        assertThat(first).isFalse();
        verify(closing).closeIfFullyRefunded(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID);
        verify(sales, never()).markRefunded(any(Long.class), any(Long.class), any(Long.class), any(), any());
        verifyNoInteractions(stock, usedPoints, earnedPoints, coupons, pickup, express, notifications, logs);
    }

    @Test
    void zeroCashLineOnPositivePayChecksEarnedPointsAndSkipsGatewayAndCashSms() {
        Order shop = shopOrder(SHOP_ID, 100L, "EXPRESS", OrderStatus.PAID);
        Order pay = payOrder(100L);
        AfterSale sale = sale(AfterSaleStatus.REFUNDING, 0L, null);

        when(orders.selectShopOrderById(SHOP_ID, LOCATION_ID)).thenReturn(shop);
        when(orders.selectShopOrdersByPayId(PAY_ID)).thenReturn(List.of(shop));
        when(orders.selectShopOrderByIdForUpdate(SHOP_ID)).thenReturn(shop);
        when(orders.selectPayOrderByIdForUpdate(PAY_ID)).thenReturn(pay);
        when(sales.selectForUpdate(SALE_ID, SHOP_ID, LOCATION_ID)).thenReturn(sale);
        when(sales.markRefunded(eq(SALE_ID), eq(SHOP_ID), eq(LOCATION_ID), any(), eq(null))).thenReturn(1);
        when(earnedPoints.revoke(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID)).thenReturn(0);
        when(ids.nextId()).thenReturn(888L);
        when(logs.insertShopLog(any(), eq(LOCATION_ID))).thenReturn(1);

        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(Isolation.READ_COMMITTED.value());
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
        try {
            boolean settled = MerchantContext.callAs(MERCHANT,
                    () -> service.settleZeroCashRefund(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID));
            assertThat(settled).isTrue();
        } finally {
            TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(null);
            TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
        }
        verify(earnedPoints).revoke(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID);
        verify(express).reconcileAfterRefund(SHOP_ID, LOCATION_ID, CUSTOMER_ID);
        verify(closing).closeIfFullyRefunded(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID);
        verifyNoInteractions(refundGateway, notifications, pickup);
    }

    private static Order payOrder(long payAmount) {
        Order pay = new Order();
        pay.setId(PAY_ID);
        pay.setMerchantId(MERCHANT);
        pay.setLevel(OrderLevel.PAY);
        pay.setCustomerId(CUSTOMER_ID);
        pay.setMemberId(MEMBER_ID);
        pay.setPayAmount(payAmount);
        pay.setStatus(OrderStatus.PAID);
        return pay;
    }

    private static Order shopOrder(long shopId, long payAmount, String fulfillmentType, OrderStatus status) {
        Order shop = new Order();
        shop.setId(shopId);
        shop.setMerchantId(MERCHANT);
        shop.setLevel(OrderLevel.SHOP);
        shop.setParentOrderId(PAY_ID);
        shop.setPayOrderId(PAY_ID);
        shop.setLocationId(LOCATION_ID);
        shop.setCustomerId(CUSTOMER_ID);
        shop.setMemberId(MEMBER_ID);
        shop.setFulfillmentType(fulfillmentType);
        shop.setPayAmount(payAmount);
        shop.setStatus(status);
        return shop;
    }

    private static AfterSale sale(AfterSaleStatus status, long refundAmount, LocalDateTime refundedAt) {
        AfterSale sale = new AfterSale();
        sale.setId(SALE_ID);
        sale.setMerchantId(MERCHANT);
        sale.setAfterSaleNo("AS202612190001");
        sale.setShopOrderId(SHOP_ID);
        sale.setLocationId(LOCATION_ID);
        sale.setType(AfterSaleType.REFUND_ONLY);
        sale.setStatus(status);
        sale.setRefundAmount(refundAmount);
        sale.setRefundedAt(refundedAt);
        sale.setCreatedBy(CUSTOMER_ID);
        return sale;
    }

    private static void reject(OrderErrorCode expected, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(expected));
    }
}
