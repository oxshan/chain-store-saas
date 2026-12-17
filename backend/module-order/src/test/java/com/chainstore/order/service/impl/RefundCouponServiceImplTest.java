package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.marketing.api.MemberCouponApi;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

class RefundCouponServiceImplTest {

    private final OrderAfterSaleService afterSales = mock(OrderAfterSaleService.class);
    private final OrderMapper orders = mock(OrderMapper.class);
    private final AfterSaleMapper sales = mock(AfterSaleMapper.class);
    private final MemberCouponApi coupons = mock(MemberCouponApi.class);
    private final RefundCouponServiceImpl service = new RefundCouponServiceImpl(
            afterSales, orders, sales, coupons, JsonMapper.builder().build());
    private final Order shop = new Order();
    private final Order item = new Order();
    private final AfterSale sale = new AfterSale();

    @BeforeEach
    void prepare() {
        shop.setId(1L);
        shop.setMerchantId(9L);
        shop.setLocationId(2L);
        shop.setCustomerId(3L);
        shop.setQuantity(2);
        shop.setPayAmount(15L);
        shop.setFreightAmount(5L);
        shop.setPointsUsed(6);
        shop.setPromotionDetail("{\"memberCouponId\":\"9223372036854775807\"}");
        shop.setReverseStatus("REFUNDED");
        item.setId(11L);
        item.setQuantity(2);
        item.setRefundedQuantity(2);
        item.setRefundedAmount(10L);
        item.setReverseStatus("REFUNDED");
        sale.setId(4L);
        sale.setMerchantId(9L);
        sale.setShopOrderId(1L);
        sale.setLocationId(2L);
        sale.setAfterSaleNo("202612171234567890");
        sale.setType(AfterSaleType.REFUND_ONLY);
        sale.setStatus(AfterSaleStatus.REFUNDED);
        sale.setRefundedAt(LocalDateTime.of(2026, 12, 17, 10, 0));
        when(orders.selectShopOrderByIdForUpdate(1)).thenReturn(shop);
        when(orders.selectItemsByShopIdForUpdate(1, 2)).thenReturn(List.of(item));
        when(sales.selectForUpdate(4, 1, 2)).thenReturn(sale);
        var total = new AfterSaleProgressBO(2, 15, 6, 0, 0, 0);
        var row = new AfterSaleProgressBO(2, 10, 6, 0, 0, 0);
        when(afterSales.lockAndReview(1, 2, 3)).thenReturn(new AfterSaleReviewBO(total, Map.of(11L, row), 5, 0));
    }

    @Test
    void returnsOriginalCouponForShop() {
        refund();
        verify(coupons).returnUsed(Long.MAX_VALUE, 1);
    }

    @ParameterizedTest
    @EnumSource(value = AfterSaleStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "REFUNDED")
    void rejectsUnsuccessfulTarget(AfterSaleStatus status) {
        sale.setStatus(status);
        conflict();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"couponAmount\":5}", "{\"memberCouponId\":0}", "[]"})
    void rejectsBrokenSnapshot(String detail) {
        shop.setPromotionDetail(detail);
        conflict();
    }

    @Test
    void requiresSuccessTimeAndSynchronizedItem() {
        item.setRefundedAmount(9L);
        conflict();
        item.setRefundedAmount(10L);
        sale.setRefundedAt(null);
        conflict();
    }

    @Test
    void checksCashPointsAndFreightIndependently() {
        shop.setPayAmount(16L);
        conflict();
        shop.setPayAmount(15L);
        shop.setPointsUsed(7);
        conflict();
        shop.setPointsUsed(6);
        shop.setFreightAmount(6L);
        conflict();
    }

    private void refund() {
        MerchantContext.runAs(9L, () -> service.returnIfFullyRefunded(1, 2, 3, 4));
    }

    private void conflict() {
        assertThatThrownBy(this::refund).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
        verifyNoInteractions(coupons);
    }
}
