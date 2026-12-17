package com.chainstore.order.service.impl;

import static com.chainstore.member.api.PointsBizType.EARN;
import static com.chainstore.member.api.PointsBizType.USE_RETURN;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.member.api.dto.PointsChangeDTO;
import com.chainstore.order.bo.AfterSaleProgressBO;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAfterSaleService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class RefundUsedPointsServiceImplTest {

    private final OrderAfterSaleService afterSales = mock(OrderAfterSaleService.class);
    private final OrderMapper orders = mock(OrderMapper.class);
    private final AfterSaleMapper sales = mock(AfterSaleMapper.class);
    private final MemberApi members = mock(MemberApi.class);
    private final PointsApi points = mock(PointsApi.class);
    private final RefundUsedPointsServiceImpl service =
            new RefundUsedPointsServiceImpl(afterSales, orders, sales, members, points);
    private final AfterSale sale = new AfterSale();
    private final PointsChangeDTO result = new PointsChangeDTO(8, 5, USE_RETURN, 4, 20, true);

    @BeforeEach
    void prepare() {
        var progress = new AfterSaleProgressBO(2, 0, 7, 1, 0, 3);
        when(afterSales.lockAndReview(1, 2, 3)).thenReturn(
                new AfterSaleReviewBO(progress, Map.of(6L, progress), 0, 0));
        Order shop = new Order();
        shop.setId(1L);
        shop.setLocationId(2L);
        shop.setCustomerId(3L);
        shop.setMerchantId(9L);
        shop.setMemberId(5L);
        shop.setQuantity(3);
        shop.setPayOrderId(7L);
        shop.setReverseStatus("IN_PROGRESS");
        Order pay = new Order();
        pay.setMemberId(5L);
        Order item = new Order();
        item.setId(6L);
        item.setQuantity(3);
        item.setMemberId(5L);
        item.setRefundedAmount(0L);
        item.setRefundedQuantity(2);
        item.setReverseStatus("IN_PROGRESS");
        when(orders.selectShopOrderByIdForUpdate(1)).thenReturn(shop);
        when(orders.selectPayOrderByIdForUpdate(7)).thenReturn(pay);
        when(orders.selectItemsByShopIdForUpdate(1, 2)).thenReturn(List.of(item));
        sale.setId(4L);
        sale.setMerchantId(9L);
        sale.setLocationId(2L);
        sale.setShopOrderId(1L);
        sale.setType(AfterSaleType.RETURN_REFUND);
        sale.setStatus(AfterSaleStatus.REFUNDED);
        sale.setRefundedAt(LocalDateTime.of(2026, 12, 17, 12, 0));
        sale.setRefundAmount(0L);
        sale.setRefundPoints(4);
        when(sales.selectForUpdate(4, 1, 2)).thenReturn(sale);
        when(members.findMemberId(3)).thenReturn(Optional.of(5L));
        when(points.returnUsed(5, 4, "AFTER_SALE:4")).thenReturn(result);
    }

    @Test
    void acceptsMatchingDuplicateForOnlyThisSale() {
        restore();
        verify(points).returnUsed(5, 4, "AFTER_SALE:4");
    }

    @Test
    void rejectsWrongMemberTypeOrAmountOnReplay() {
        result.setMemberId(99);
        reject();
        result.setMemberId(5);
        result.setBizType(EARN);
        reject();
        result.setBizType(USE_RETURN);
        result.setChangePoints(3);
        reject();
    }

    @Test
    void skipsZeroPoints() {
        sale.setRefundPoints(0);
        restore();
        verifyNoInteractions(members, points);
    }

    @ParameterizedTest
    @EnumSource(value = AfterSaleStatus.class, names = "REFUNDED", mode = EnumSource.Mode.EXCLUDE)
    void rejectsUnsuccessfulSale(AfterSaleStatus status) {
        sale.setStatus(status);
        reject();
        verifyNoInteractions(points);
    }

    @Test
    void rejectsMissingOrReplacedMember() {
        when(members.findMemberId(3)).thenReturn(Optional.empty()).thenReturn(Optional.of(8L));
        reject();
        reject();
        verifyNoInteractions(points);
    }

    private void reject() {
        assertThatThrownBy(this::restore).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
    }

    private void restore() {
        MerchantContext.runAs(9L, () -> service.restore(1, 2, 3, 4));
    }
}
