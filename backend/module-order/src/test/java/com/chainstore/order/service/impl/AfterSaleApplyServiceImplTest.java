package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.enums.AfterSaleType.REFUND_ONLY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.bo.RefundQuoteBO;
import com.chainstore.order.bo.RefundQuoteLineBO;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundQuoteService;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

class AfterSaleApplyServiceImplTest {

    private final RefundQuoteService quotes = mock();
    private final OrderMapper orders = mock();
    private final AfterSaleMapper sales = mock();
    private final AfterSaleItemMapper lines = mock();
    private final OrderOperateLogMapper logs = mock();
    private final OrderAfterSaleService reviews = mock();
    private final AfterSaleApplyServiceImpl service = new AfterSaleApplyServiceImpl(quotes, orders, sales, lines,
            logs, reviews, mock(SnowflakeIdGenerator.class), mock(OrderNoGenerator.class), Clock.systemUTC());
    private final List<AfterSaleSelectionBO> items = List.of(new AfterSaleSelectionBO(3L, 1));

    @Test
    void rejectsInvalidTextBeforeLocking() {
        conflict(null, null);
        conflict(" \t　", null);
        conflict("退".repeat(65), null);
        conflict("退款", "说".repeat(501));
        verifyNoInteractions(quotes, orders, sales, lines, logs, reviews);
    }

    @Test
    void requiresExactlyOneWriteForEachRow() {
        prepare();
        when(sales.insertForShop(any(), eq(2L))).thenReturn(0, 1);
        conflict("退款", null);
        verifyNoInteractions(lines, logs, reviews);
        when(lines.insertForShop(any(), eq(1L), eq(4L))).thenReturn(2, 1);
        conflict("退款", null);
        verifyNoInteractions(logs, reviews);
        when(logs.insertShopLog(any(), eq(4L))).thenReturn(0);
        conflict("退款", null);
        verifyNoInteractions(reviews);
    }

    @Test
    void translatesDuplicateNumberWithoutProceeding() {
        prepare();
        when(sales.insertForShop(any(), eq(2L))).thenThrow(new DuplicateKeyException("duplicate"));
        conflict("退款", null);
        verifyNoInteractions(lines, logs, reviews);
    }

    private void prepare() {
        var shop = new Order();
        shop.setId(1L);
        shop.setCustomerId(2L);
        shop.setLocationId(4L);
        when(orders.selectShopOrderByIdForUpdate(1L)).thenReturn(shop);
        var line = new RefundQuoteLineBO(3L, 1, 1, 30L, 3);
        when(quotes.quote(1L, 2L, REFUND_ONLY, items)).thenReturn(new RefundQuoteBO(List.of(line), 5L, 35L, 3));
    }

    private void conflict(String reason, String description) {
        assertThatThrownBy(() -> service.apply(1L, 2L, REFUND_ONLY, items, reason, description))
                .isInstanceOfSatisfying(BizException.class,
                        error -> assertThat(error.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
    }
}
