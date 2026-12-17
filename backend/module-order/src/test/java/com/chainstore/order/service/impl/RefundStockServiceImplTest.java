package com.chainstore.order.service.impl;

import static com.chainstore.inventory.api.dto.StockBizType.REFUND_RETURN;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.order.bo.AfterSaleProgressBO;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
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

class RefundStockServiceImplTest {

    private final OrderAfterSaleService afterSales = mock(OrderAfterSaleService.class);
    private final OrderMapper orders = mock(OrderMapper.class);
    private final AfterSaleMapper sales = mock(AfterSaleMapper.class);
    private final AfterSaleItemMapper lines = mock(AfterSaleItemMapper.class);
    private final StockApi stocks = mock(StockApi.class);
    private final RefundStockServiceImpl service = new RefundStockServiceImpl(afterSales, orders, sales, lines, stocks);
    private final AfterSale sale = new AfterSale();
    private final Order first = item(11L);

    @BeforeEach
    void prepare() {
        var progress = new AfterSaleProgressBO(2, 0, 0, 1, 0, 0);
        var total = new AfterSaleProgressBO(4, 0, 0, 2, 0, 0);
        when(afterSales.lockAndReview(1, 2, 3)).thenReturn(
                new AfterSaleReviewBO(total, Map.of(11L, progress, 12L, progress), 0, 0));
        Order shop = new Order();
        shop.setId(1L);
        shop.setMerchantId(9L);
        shop.setLocationId(2L);
        shop.setCustomerId(3L);
        shop.setQuantity(6);
        shop.setReverseStatus("IN_PROGRESS");
        when(orders.selectShopOrderByIdForUpdate(1)).thenReturn(shop);
        when(orders.selectItemsByShopIdForUpdate(1, 2)).thenReturn(List.of(first, item(12L)));
        sale.setId(4L);
        sale.setMerchantId(9L);
        sale.setShopOrderId(1L);
        sale.setLocationId(2L);
        sale.setAfterSaleNo("202612171234567890");
        sale.setType(AfterSaleType.RETURN_REFUND);
        sale.setStatus(AfterSaleStatus.REFUNDED);
        sale.setRefundedAt(LocalDateTime.of(2026, 12, 17, 10, 0));
        when(sales.selectForUpdate(4, 1, 2)).thenReturn(sale);
        when(lines.selectHistoryForUpdate(1)).thenReturn(List.of(
                line(4, 11, 1), line(4, 12, 2), line(5, 11, 1), line(6, 11, 1), line(6, 12, 1)));
    }

    @Test
    void aggregatesOnlyThisZeroCashSaleByActualSku() {
        restore();
        verify(stocks).restore(2, List.of(new StockLine(88L, 3)), REFUND_RETURN, sale.getAfterSaleNo());
    }

    @ParameterizedTest
    @EnumSource(value = AfterSaleStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "REFUNDED")
    void refusesUnsuccessfulSale(AfterSaleStatus status) {
        sale.setStatus(status);
        conflict();
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 3, Integer.MAX_VALUE})
    void refusesQuantityOutsideSuccessfulProgress(int quantity) {
        when(lines.selectHistoryForUpdate(1)).thenReturn(List.of(line(4, 11, quantity)));
        conflict();
    }

    @Test
    void refusesMissingSuccessTimeOrBusinessKey() {
        sale.setAfterSaleNo(" ");
        conflict();
        sale.setAfterSaleNo("202612171234567890");
        sale.setRefundedAt(null);
        conflict();
    }

    @Test
    void refusesMissingActualSkuAndUnsynchronizedTotals() {
        first.setSkuId(null);
        conflict();
        first.setSkuId(88L);
        first.setRefundedQuantity(1);
        conflict();
        first.setRefundedQuantity(2);
        first.setRefundedAmount(1L);
        conflict();
    }

    private void restore() {
        MerchantContext.runAs(9, () -> service.restore(1, 2, 3, 4));
    }

    private void conflict() {
        assertThatThrownBy(this::restore).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
        verifyNoInteractions(stocks);
    }

    private Order item(long id) {
        Order item = new Order();
        item.setId(id);
        item.setQuantity(3);
        item.setReverseStatus("IN_PROGRESS");
        item.setRefundedQuantity(2);
        item.setRefundedAmount(0L);
        item.setSkuId(88L);
        item.setHqSkuId(99L);
        return item;
    }

    private AfterSaleItem line(long saleId, long itemId, int quantity) {
        var line = new AfterSaleItem();
        line.setMerchantId(9L);
        line.setAfterSaleId(saleId);
        line.setItemOrderId(itemId);
        line.setQuantity(quantity);
        return line;
    }
}
