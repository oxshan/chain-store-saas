package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.order.bo.AfterSaleRowBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class AfterSaleReceiptServiceImplTest {
    @ParameterizedTest
    @EnumSource(AfterSaleStatus.class)
    void onlyPendingReceiveCanProduceAnIntent(AfterSaleStatus status) {
        var sale = reviewed();
        sale.setStatus(status);
        switch (status) {
            case PENDING_RECEIVE -> assertThat(AfterSaleReceiptServiceImpl.firstReceipt(sale)).isTrue();
            case REFUNDING -> assertThat(AfterSaleReceiptServiceImpl.firstReceipt(sale)).isFalse();
            default -> assertThatThrownBy(() -> AfterSaleReceiptServiceImpl.firstReceipt(sale))
                    .isInstanceOf(BizException.class);
        }
        sale.setType(AfterSaleType.REFUND_ONLY);
        assertThatThrownBy(() -> AfterSaleReceiptServiceImpl.firstReceipt(sale)).isInstanceOf(BizException.class);
    }

    @Test
    void incompleteOrContradictoryHistoryFailsClosed() {
        var sale = reviewed();
        sale.setReviewedBy(null);
        assertThatThrownBy(() -> AfterSaleReceiptServiceImpl.firstReceipt(sale)).isInstanceOf(BizException.class);
        sale.setReviewedBy(1L);
        sale.setReturnWaybillNo(" ");
        assertThatThrownBy(() -> AfterSaleReceiptServiceImpl.firstReceipt(sale)).isInstanceOf(BizException.class);
        sale.setReturnWaybillNo("123");
        sale.setRejectReason("拒收");
        assertThatThrownBy(() -> AfterSaleReceiptServiceImpl.firstReceipt(sale)).isInstanceOf(BizException.class);
    }

    private AfterSaleRowBO reviewed() {
        var sale = new AfterSaleRowBO();
        sale.setType(AfterSaleType.RETURN_REFUND);
        sale.setStatus(AfterSaleStatus.PENDING_RECEIVE);
        sale.setReviewedBy(1L);
        sale.setReviewedAt(LocalDateTime.of(2026, 12, 1, 12, 0));
        sale.setReturnCompanyCode("SF");
        sale.setReturnWaybillNo("123");
        return sale;
    }
}
