package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.AfterSaleProgressBO;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundPickupService;
import com.chainstore.store.api.PickupSlotApi;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class RefundPickupServiceImplTest {

    private final OrderAfterSaleService afterSales = mock(OrderAfterSaleService.class);
    private final OrderMapper orders = mock(OrderMapper.class);
    private final AfterSaleMapper sales = mock(AfterSaleMapper.class);
    private final PickupCodeApi codes = mock(PickupCodeApi.class);
    private final PickupSlotApi slots = mock(PickupSlotApi.class);
    private final RefundPickupService service = new RefundPickupServiceImpl(afterSales, orders, sales, codes, slots);
    private final Order shop = new Order();
    private final Order item = new Order();
    private final AfterSale sale = new AfterSale();
    private final PickupCodeDTO code = PickupCodeDTO.builder().shopOrderId(1L).locationId(8L)
            .status(PickupCodeStatus.UNUSED).build();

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
        shop.setOrderNo("202612171234567890");
        shop.setFulfillmentType("PICKUP");
        shop.setPickupLocationId(8L);
        shop.setStatus(OrderStatus.PAID);
        shop.setReverseStatus("REFUNDED");
        item.setId(11L);
        item.setQuantity(2);
        item.setStatus(OrderStatus.PAID);
        item.setRefundedQuantity(2);
        item.setRefundedAmount(10L);
        item.setReverseStatus("REFUNDED");
        sale.setId(4L);
        sale.setMerchantId(9L);
        sale.setShopOrderId(1L);
        sale.setLocationId(2L);
        sale.setAfterSaleNo("202612171234567891");
        sale.setType(AfterSaleType.REFUND_ONLY);
        sale.setStatus(AfterSaleStatus.REFUNDED);
        sale.setRefundedAt(LocalDateTime.of(2026, 12, 17, 10, 0));
        when(orders.selectShopOrderByIdForUpdate(1)).thenReturn(shop);
        when(orders.selectItemsByShopIdForUpdate(1, 2)).thenReturn(List.of(item));
        when(sales.selectForUpdate(4, 1, 2)).thenReturn(sale);
        var total = new AfterSaleProgressBO(2, 15, 6, 0, 0, 0);
        var row = new AfterSaleProgressBO(2, 10, 6, 0, 0, 0);
        when(afterSales.lockAndReview(1, 2, 3)).thenReturn(new AfterSaleReviewBO(total, Map.of(11L, row), 5, 0));
        when(codes.findByShopOrderId(1)).thenReturn(Optional.of(code));
    }

    @Test
    void fallsBackToShopLocationOnlyWhenPickupLocationMissing() {
        code.setLocationId(2L);
        conflict();
        shop.setPickupLocationId(null);
        code.setStatus(PickupCodeStatus.VOID);
        refund();
        verify(codes, never()).voidByShopOrderId(1);
        verify(slots).release(shop.getOrderNo());
    }

    @Test
    void acceptsAlreadyClosedFullyRefundedItemBeforeShopCloses() {
        item.setStatus(OrderStatus.CLOSED);
        code.setStatus(PickupCodeStatus.VOID);
        refund();
        verify(slots).release(shop.getOrderNo());
    }

    @Test
    void keepsVerifiedPickupAndRejectsConflictingReceipt() {
        code.setStatus(PickupCodeStatus.USED);
        code.setVerifiedAt(sale.getRefundedAt().minusHours(1));
        code.setVerifiedBy(7L);
        conflict();
        shop.setStatus(OrderStatus.RECEIVED);
        item.setStatus(OrderStatus.RECEIVED);
        shop.setReceiveTime(code.getVerifiedAt());
        shop.setReceiveType("PICKUP_VERIFY");
        item.setReceiveTime(code.getVerifiedAt());
        item.setReceiveType("PICKUP_VERIFY");
        refund();
        code.setStatus(PickupCodeStatus.UNUSED);
        conflict();
        verify(codes, never()).voidByShopOrderId(1);
        verifyNoInteractions(slots);
    }

    @Test
    void rejectsWrongShopMissingCodeAndFailedVoid() {
        code.setShopOrderId(7L);
        conflict();
        code.setShopOrderId(1L);
        conflict();
        verify(codes).voidByShopOrderId(1);
        when(codes.findByShopOrderId(1)).thenReturn(Optional.empty());
        conflict();
    }

    @ParameterizedTest
    @EnumSource(value = AfterSaleStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "REFUNDED")
    void rejectsUnsuccessfulTarget(AfterSaleStatus status) {
        sale.setStatus(status);
        conflict();
        verifyNoInteractions(codes);
    }

    @Test
    void requiresSynchronizedCashPointsFreightAndSuccessTime() {
        shop.setPayAmount(16L);
        conflict();
        shop.setPayAmount(15L);
        shop.setPointsUsed(7);
        conflict();
        shop.setPointsUsed(6);
        shop.setFreightAmount(6L);
        conflict();
        shop.setFreightAmount(5L);
        item.setRefundedAmount(9L);
        conflict();
        item.setRefundedAmount(10L);
        sale.setRefundedAt(null);
        conflict();
        verifyNoInteractions(codes);
    }

    private void refund() {
        MerchantContext.runAs(9L, () -> service.releaseIfFullyRefunded(1, 2, 3, 4));
    }

    private void conflict() {
        assertThatThrownBy(this::refund).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
        verifyNoInteractions(slots);
    }
}
