package com.chainstore.order.service.impl;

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
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.mapper.RefundCloseMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.model.Order;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.databind.json.JsonMapper;

class RefundCloseServiceImplTest {

    private final OrderMapper orders = mock(OrderMapper.class);
    private final RefundCloseMapper closing = mock(RefundCloseMapper.class);
    private final AfterSaleMapper sales = mock(AfterSaleMapper.class);
    private final AfterSaleItemMapper lines = mock(AfterSaleItemMapper.class);
    private final OrderOperateLogMapper logs = mock(OrderOperateLogMapper.class);
    private final Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
    private final LocalDateTime now = LocalDateTime.now(clock);
    private final RefundCloseServiceImpl service = new RefundCloseServiceImpl(orders, closing, sales, lines, logs,
            mock(SnowflakeIdGenerator.class), clock, JsonMapper.builder().build());
    private final Order pay = order(1, OrderLevel.PAY, null);
    private final Order shop = order(2, OrderLevel.SHOP, 1L);
    private final Order item = order(3, OrderLevel.ITEM, 2L);
    private final AfterSale target = new AfterSale();
    private final AfterSaleItem line = new AfterSaleItem();

    @BeforeEach
    void prepare() {
        item.setRefundedQuantity(1);
        item.setRefundedAmount(10L);
        target.setId(4L);
        target.setMerchantId(9L);
        target.setShopOrderId(2L);
        target.setLocationId(5L);
        target.setAfterSaleNo("202612170000000001");
        target.setType(AfterSaleType.RETURN_REFUND);
        target.setStatus(AfterSaleStatus.REFUNDED);
        target.setRefundedAt(now);
        target.setRefundAmount(10L);
        target.setRefundPoints(2);
        line.setMerchantId(9L);
        line.setAfterSaleId(4L);
        line.setItemOrderId(3L);
        line.setQuantity(1);
        line.setRefundAmount(10L);
        line.setRefundPoints(2);
        when(orders.selectShopOrderByIdForUpdate(2)).thenReturn(shop);
        when(closing.lockItems(2)).thenReturn(List.of(item));
        when(orders.selectPayOrderByIdForUpdate(1)).thenReturn(pay);
        when(orders.selectShopOrdersByPayId(1)).thenReturn(List.of(shop));
        when(sales.selectHistoryForUpdate(2)).thenReturn(List.of(target));
        when(lines.selectHistoryForUpdate(2)).thenReturn(List.of(line));
    }

    @Test
    void locksInOrderAndStopsOnLostUpdate() {
        conflict();
        var sequence = inOrder(orders, closing, sales, lines);
        sequence.verify(orders).selectShopOrderByIdForUpdate(2);
        sequence.verify(closing).lockItems(2);
        sequence.verify(orders).selectPayOrderByIdForUpdate(1);
        sequence.verify(sales).selectHistoryForUpdate(2);
        sequence.verify(lines).selectHistoryForUpdate(2);
        sequence.verify(closing).close(item, now);
        verifyNoInteractions(logs);
    }

    @Test
    void abortsOnMissingSystemLog() {
        when(closing.close(item, now)).thenReturn(1);
        conflict();
        verify(logs).insertItemLog(any(), eq(5L));
        verify(closing, never()).close(shop, now);
    }

    @ParameterizedTest
    @EnumSource(value = AfterSaleStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "REFUNDED")
    void rejectsOtherTargetStates(AfterSaleStatus status) {
        target.setStatus(status);
        rejectBeforeWrite();
    }

    @Test
    void rejectsMissingReceiptWrongLineAndMismatchedPoints() {
        target.setRefundedAt(null);
        rejectBeforeWrite();
        target.setRefundedAt(now);
        line.setItemOrderId(99L);
        rejectBeforeWrite();
        line.setItemOrderId(3L);
        line.setRefundPoints(1);
        target.setRefundPoints(1);
        rejectBeforeWrite();
    }

    @Test
    void rejectsMixedTerminalStatesAndMultipleShops() {
        pay.setStatus(OrderStatus.CLOSED);
        rejectBeforeWrite();
        pay.setStatus(OrderStatus.PAID);
        when(orders.selectShopOrdersByPayId(1)).thenReturn(List.of(shop, order(6, OrderLevel.SHOP, 1L)));
        rejectBeforeWrite();
    }

    private void rejectBeforeWrite() {
        conflict();
        verify(closing, never()).close(any(), any());
        verifyNoInteractions(logs);
    }

    private void conflict() {
        assertThatThrownBy(() -> MerchantContext.runAs(9L, () -> service.closeIfFullyRefunded(2, 5, 7, 4)))
                .isInstanceOfSatisfying(BizException.class,
                        failure -> assertThat(failure.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
    }

    private Order order(long id, OrderLevel level, Long parent) {
        var order = new Order();
        order.setId(id);
        order.setLevel(level);
        order.setMerchantId(9L);
        order.setCustomerId(7L);
        order.setParentOrderId(parent);
        if (parent != null) {
            order.setLocationId(5L);
            order.setPayOrderId(1L);
            order.setReverseStatus("REFUNDED");
        }
        order.setQuantity(1);
        order.setPayAmount(10L);
        order.setPointsUsed(2);
        order.setFreightAmount(0L);
        order.setStatus(OrderStatus.SHIPPED);
        return order;
    }
}
