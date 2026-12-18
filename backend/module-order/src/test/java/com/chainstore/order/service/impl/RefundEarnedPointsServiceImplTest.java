package com.chainstore.order.service.impl;

import static com.chainstore.member.api.PointsBizType.EARN;
import static com.chainstore.member.api.PointsBizType.EARN_REVOKE;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.ErrorCode;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.member.api.dto.PointsChangeDTO;
import com.chainstore.order.bo.AfterSaleProgressBO;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAfterSaleService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;

class RefundEarnedPointsServiceImplTest {

    private static final long MERCHANT = 9L;
    private static final long SHOP = 1L;
    private static final long LOCATION = 2L;
    private static final long CUSTOMER = 3L;
    private static final long SALE = 4L;
    private static final long MEMBER = 5L;
    private static final long ITEM = 6L;
    private static final long PAY = 7L;
    private static final String PAY_NO = "PAY-7";
    private static final LocalDateTime REFUNDED_AT = LocalDateTime.of(2026, 12, 18, 12, 0);

    private final OrderAfterSaleService afterSales = mock(OrderAfterSaleService.class);
    private final OrderMapper orders = mock(OrderMapper.class);
    private final AfterSaleMapper sales = mock(AfterSaleMapper.class);
    private final MemberApi members = mock(MemberApi.class);
    private final PointsApi points = mock(PointsApi.class);
    private final RefundEarnedPointsServiceImpl service =
            new RefundEarnedPointsServiceImpl(afterSales, orders, sales, members, points);

    private Order shop;
    private Order pay;
    private Order item;
    private AfterSale sale;
    private AfterSaleReviewBO review;

    @BeforeEach
    void prepare() {
        shop = shopOrder(SHOP, LOCATION, 3, 1000L, "PARTIAL_REFUNDED");
        pay = new Order();
        pay.setId(PAY);
        pay.setLevel(OrderLevel.PAY);
        pay.setMerchantId(MERCHANT);
        pay.setOrderNo(PAY_NO);
        pay.setCustomerId(CUSTOMER);
        pay.setMemberId(MEMBER);
        pay.setPayAmount(1000L);

        item = new Order();
        item.setId(ITEM);
        item.setLevel(OrderLevel.ITEM);
        item.setMerchantId(MERCHANT);
        item.setLocationId(LOCATION);
        item.setCustomerId(CUSTOMER);
        item.setMemberId(MEMBER);
        item.setParentOrderId(SHOP);
        item.setPayOrderId(PAY);
        item.setQuantity(3);
        item.setPayAmount(1000L);
        item.setRefundedQuantity(1);
        item.setRefundedAmount(333L);
        item.setReverseStatus("PARTIAL_REFUNDED");

        sale = afterSale(SALE, SHOP, LOCATION, AfterSaleStatus.REFUNDED, REFUNDED_AT, 333L);

        var progress = new AfterSaleProgressBO(1, 333L, 0, 0, 0L, 0);
        review = new AfterSaleReviewBO(progress, Map.of(ITEM, progress), 0L, 0L);

        when(orders.selectShopOrderById(SHOP, LOCATION)).thenReturn(shop);
        when(orders.selectShopOrdersByPayId(PAY)).thenReturn(List.of(shop));
        when(orders.selectShopOrderByIdForUpdate(SHOP)).thenReturn(shop);
        when(orders.selectPayOrderByIdForUpdate(PAY)).thenReturn(pay);
        when(orders.selectItemsByShopIdForUpdate(SHOP, LOCATION)).thenReturn(List.of(item));
        when(afterSales.lockAndReview(SHOP, LOCATION, CUSTOMER)).thenReturn(review);
        when(sales.selectHistoryForUpdate(SHOP)).thenReturn(List.of(sale));
        when(sales.selectForUpdate(SALE, SHOP, LOCATION)).thenReturn(sale);
        when(members.findMemberId(CUSTOMER)).thenReturn(Optional.of(MEMBER));
        when(points.findOriginalEarnedPoints(MEMBER, PAY_NO)).thenReturn(OptionalInt.of(10));
        when(points.revokeEarned(MEMBER, 3, "AFTER_SALE:" + SALE))
                .thenReturn(new PointsChangeDTO(88L, MEMBER, EARN_REVOKE, -3, 7, false));
    }

    @Test
    void enforcesShopAscThenPayThenReviewAndHistoryLockOrderAcrossMultiShopPay() {
        Order earlierShop = shopOrder(10L, 20L, 1, 333L, "REFUNDED");
        Order targetShop = shopOrder(30L, LOCATION, 2, 667L, "PARTIAL_REFUNDED");
        pay.setPayAmount(1000L);
        item.setParentOrderId(30L);
        AfterSale earlierSale = afterSale(40L, 10L, 20L, AfterSaleStatus.REFUNDED, REFUNDED_AT.minusMinutes(1), 333L);
        AfterSale targetSale = afterSale(50L, 30L, LOCATION, AfterSaleStatus.REFUNDED, REFUNDED_AT, 333L);

        when(orders.selectShopOrderById(30L, LOCATION)).thenReturn(targetShop);
        // Deliberately return unsorted shops to verify ascending lock order.
        when(orders.selectShopOrdersByPayId(PAY)).thenReturn(List.of(targetShop, earlierShop));
        when(orders.selectShopOrderByIdForUpdate(10L)).thenReturn(earlierShop);
        when(orders.selectShopOrderByIdForUpdate(30L)).thenReturn(targetShop);
        when(orders.selectItemsByShopIdForUpdate(30L, LOCATION)).thenReturn(List.of(item));
        when(afterSales.lockAndReview(30L, LOCATION, CUSTOMER)).thenReturn(review);
        when(sales.selectHistoryForUpdate(10L)).thenReturn(List.of(earlierSale));
        when(sales.selectHistoryForUpdate(30L)).thenReturn(List.of(targetSale));
        when(sales.selectForUpdate(50L, 30L, LOCATION)).thenReturn(targetSale);
        when(points.revokeEarned(MEMBER, 3, "AFTER_SALE:50"))
                .thenReturn(new PointsChangeDTO(99L, MEMBER, EARN_REVOKE, -3, 4, false));

        int revoked = MerchantContext.callAs(MERCHANT, () -> service.revoke(30L, LOCATION, CUSTOMER, 50L));
        assertThat(revoked).isEqualTo(3);

        InOrder order = inOrder(orders, afterSales, sales, members, points);
        order.verify(orders).selectShopOrderById(30L, LOCATION);
        order.verify(orders).selectShopOrdersByPayId(PAY);
        order.verify(orders).selectShopOrderByIdForUpdate(10L);
        order.verify(orders).selectShopOrderByIdForUpdate(30L);
        order.verify(orders).selectPayOrderByIdForUpdate(PAY);
        order.verify(afterSales).lockAndReview(30L, LOCATION, CUSTOMER);
        order.verify(sales).selectHistoryForUpdate(10L);
        order.verify(sales).selectHistoryForUpdate(30L);
        order.verify(sales).selectForUpdate(50L, 30L, LOCATION);
        order.verify(orders).selectItemsByShopIdForUpdate(30L, LOCATION);
        order.verify(members).findMemberId(CUSTOMER);
        order.verify(points).findOriginalEarnedPoints(MEMBER, PAY_NO);
        order.verify(points).revokeEarned(MEMBER, 3, "AFTER_SALE:50");
    }

    @Test
    void returnsActualRevokedPointsWhenBalanceClampedToZeroIncludingReplay() {
        when(points.revokeEarned(MEMBER, 3, "AFTER_SALE:" + SALE))
                .thenReturn(new PointsChangeDTO(88L, MEMBER, EARN_REVOKE, -2, 0, false))
                .thenReturn(new PointsChangeDTO(88L, MEMBER, EARN_REVOKE, -2, 0, true))
                .thenReturn(new PointsChangeDTO(89L, MEMBER, EARN_REVOKE, 0, 0, false));

        assertThat(revoke()).isEqualTo(2);
        assertThat(revoke()).isEqualTo(2);
        assertThat(revoke()).isZero();
    }

    @Test
    void rejectsInvalidOrMismatchedPointsResult() {
        when(points.revokeEarned(MEMBER, 3, "AFTER_SALE:" + SALE))
                .thenReturn(null)
                .thenReturn(new PointsChangeDTO(88L, 999L, EARN_REVOKE, -3, 7, false))
                .thenReturn(new PointsChangeDTO(88L, MEMBER, EARN, -3, 7, false))
                .thenReturn(new PointsChangeDTO(88L, MEMBER, EARN_REVOKE, 3, 13, false))
                .thenReturn(new PointsChangeDTO(88L, MEMBER, EARN_REVOKE, -4, 6, false))
                .thenReturn(new PointsChangeDTO(88L, MEMBER, EARN_REVOKE, -3, -1, false))
                // Partial deduction with positive balanceAfter indicates a mismatched pre-existing duplicate ledger.
                .thenReturn(new PointsChangeDTO(88L, MEMBER, EARN_REVOKE, -1, 9, true));

        for (int i = 0; i < 7; i++) {
            reject(ORDER_STATUS_CONFLICT);
        }
    }

    @Test
    void zeroCashAfterSaleOnPositivePayChecksOriginalFirstAndSkipsRevoke() {
        sale.setRefundAmount(0L);
        item.setRefundedAmount(0L);
        var progress = new AfterSaleProgressBO(1, 0L, 0, 0, 0L, 0);
        when(afterSales.lockAndReview(SHOP, LOCATION, CUSTOMER))
                .thenReturn(new AfterSaleReviewBO(progress, Map.of(ITEM, progress), 0L, 0L));

        when(points.findOriginalEarnedPoints(MEMBER, PAY_NO)).thenReturn(OptionalInt.empty());
        reject(ORDER_STATUS_CONFLICT);
        verify(points, never()).revokeEarned(anyLong(), anyInt(), anyString());

        when(points.findOriginalEarnedPoints(MEMBER, PAY_NO)).thenReturn(OptionalInt.of(10));
        assertThat(revoke()).isZero();
        verify(points, never()).revokeEarned(anyLong(), anyInt(), anyString());
    }

    @Test
    void zeroPayOrderHandlesEmptyZeroAndPositiveOriginalEarned() {
        pay.setPayAmount(0L);
        shop.setPayAmount(0L);
        item.setPayAmount(0L);
        item.setRefundedAmount(0L);
        sale.setRefundAmount(0L);
        var progress = new AfterSaleProgressBO(1, 0L, 0, 0, 0L, 0);
        when(afterSales.lockAndReview(SHOP, LOCATION, CUSTOMER))
                .thenReturn(new AfterSaleReviewBO(progress, Map.of(ITEM, progress), 0L, 0L));

        when(points.findOriginalEarnedPoints(MEMBER, PAY_NO)).thenReturn(OptionalInt.empty());
        assertThat(revoke()).isZero();

        when(points.findOriginalEarnedPoints(MEMBER, PAY_NO)).thenReturn(OptionalInt.of(0));
        assertThat(revoke()).isZero();

        when(points.findOriginalEarnedPoints(MEMBER, PAY_NO)).thenReturn(OptionalInt.of(1));
        reject(ORDER_STATUS_CONFLICT);
        verify(points, never()).revokeEarned(anyLong(), anyInt(), anyString());
    }

    @Test
    void positivePayOrderRejectsMissingOriginalAndSkipsZeroOriginal() {
        when(points.findOriginalEarnedPoints(MEMBER, PAY_NO)).thenReturn(OptionalInt.empty());
        reject(ORDER_STATUS_CONFLICT);

        when(points.findOriginalEarnedPoints(MEMBER, PAY_NO)).thenReturn(OptionalInt.of(0));
        assertThat(revoke()).isZero();
        verify(points, never()).revokeEarned(anyLong(), anyInt(), anyString());
    }

    @Test
    void hidesUnauthorizedOrMissingResourcesWithOrderNotFound() {
        assertThatThrownBy(() -> MerchantContext.callAs(MERCHANT, () -> service.revoke(0, LOCATION, CUSTOMER, SALE)))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode()).isEqualTo(ORDER_NOT_FOUND));
        assertThatThrownBy(() -> MerchantContext.callAs(MERCHANT, () -> service.revoke(SHOP, 0, CUSTOMER, SALE)))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode()).isEqualTo(ORDER_NOT_FOUND));
        assertThatThrownBy(() -> MerchantContext.callAs(MERCHANT + 1, () -> service.revoke(SHOP, LOCATION, CUSTOMER, SALE)))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode()).isEqualTo(ORDER_NOT_FOUND));
        assertThatThrownBy(() -> MerchantContext.callAs(MERCHANT, () -> service.revoke(SHOP, LOCATION, CUSTOMER + 1, SALE)))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode()).isEqualTo(ORDER_NOT_FOUND));

        when(sales.selectForUpdate(SALE, SHOP, LOCATION)).thenReturn(null);
        reject(ORDER_NOT_FOUND);
        verifyNoInteractions(points);
    }

    @ParameterizedTest
    @EnumSource(value = AfterSaleStatus.class, names = "REFUNDED", mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonRefundedTargetAfterSale(AfterSaleStatus status) {
        sale.setStatus(status);
        reject(ORDER_STATUS_CONFLICT);
        verifyNoInteractions(points);
    }

    @Test
    void rejectsInvalidRefundTimestampsAmountsSyncAndMembership() {
        sale.setRefundedAt(null);
        reject(ORDER_STATUS_CONFLICT);
        sale.setRefundedAt(REFUNDED_AT);

        sale.setRefundAmount(-1L);
        reject(ORDER_STATUS_CONFLICT);
        sale.setRefundAmount(333L);

        AfterSale excess = afterSale(99L, SHOP, LOCATION, AfterSaleStatus.REFUNDED, REFUNDED_AT.plusMinutes(1), 668L);
        when(sales.selectHistoryForUpdate(SHOP)).thenReturn(List.of(sale, excess));
        reject(ORDER_STATUS_CONFLICT);
        when(sales.selectHistoryForUpdate(SHOP)).thenReturn(List.of(sale));

        shop.setReverseStatus("IN_PROGRESS");
        reject(ORDER_STATUS_CONFLICT);
        shop.setReverseStatus("PARTIAL_REFUNDED");

        item.setRefundedAmount(0L);
        reject(ORDER_STATUS_CONFLICT);
        item.setRefundedAmount(333L);

        pay.setMemberId(999L);
        reject(ORDER_STATUS_CONFLICT);
        pay.setMemberId(MEMBER);

        item.setMemberId(999L);
        reject(ORDER_STATUS_CONFLICT);
        item.setMemberId(MEMBER);

        when(members.findMemberId(CUSTOMER)).thenReturn(Optional.empty()).thenReturn(Optional.of(888L));
        reject(ORDER_STATUS_CONFLICT);
        reject(ORDER_STATUS_CONFLICT);
        verifyNoInteractions(points);
    }

    private Order shopOrder(long id, long locationId, int qty, long payAmount, String reverseStatus) {
        Order order = new Order();
        order.setId(id);
        order.setLevel(OrderLevel.SHOP);
        order.setMerchantId(MERCHANT);
        order.setLocationId(locationId);
        order.setCustomerId(CUSTOMER);
        order.setMemberId(MEMBER);
        order.setParentOrderId(PAY);
        order.setPayOrderId(PAY);
        order.setQuantity(qty);
        order.setPayAmount(payAmount);
        order.setReverseStatus(reverseStatus);
        return order;
    }

    private AfterSale afterSale(long id, long shopId, long locationId, AfterSaleStatus status,
                                LocalDateTime refundedAt, long amount) {
        AfterSale row = new AfterSale();
        row.setId(id);
        row.setMerchantId(MERCHANT);
        row.setShopOrderId(shopId);
        row.setLocationId(locationId);
        row.setType(AfterSaleType.REFUND_ONLY);
        row.setStatus(status);
        row.setRefundedAt(refundedAt);
        row.setRefundAmount(amount);
        row.setRefundPoints(0);
        return row;
    }

    private int revoke() {
        return MerchantContext.callAs(MERCHANT, () -> service.revoke(SHOP, LOCATION, CUSTOMER, SALE));
    }

    private void reject(ErrorCode expected) {
        assertThatThrownBy(this::revoke).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(expected));
    }
}
