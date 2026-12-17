package com.chainstore.order.service.impl;

import static com.chainstore.common.sms.SmsTemplate.REFUND_SUCCEEDED;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.common.error.BizException;
import com.chainstore.common.notification.NotificationPublisher;
import com.chainstore.common.tenant.MerchantContext;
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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class RefundNotificationServiceImplTest {

    private final OrderAfterSaleService afterSales = mock(OrderAfterSaleService.class);
    private final OrderMapper orders = mock(OrderMapper.class);
    private final AfterSaleMapper sales = mock(AfterSaleMapper.class);
    private final CustomerApi customers = mock(CustomerApi.class);
    private final NotificationPublisher publisher = mock(NotificationPublisher.class);
    private final RefundNotificationServiceImpl service = new RefundNotificationServiceImpl(
            afterSales, orders, sales, customers, publisher);
    private final AfterSale sale = new AfterSale();
    private final Order item = new Order();

    @BeforeEach
    void prepare() {
        var shop = new Order();
        shop.setId(1L);
        shop.setMerchantId(9L);
        shop.setLocationId(2L);
        shop.setCustomerId(3L);
        shop.setQuantity(2);
        shop.setReverseStatus("PARTIAL_REFUNDED");
        item.setId(11L);
        item.setQuantity(2);
        item.setRefundedQuantity(1);
        item.setRefundedAmount(1L);
        item.setReverseStatus("PARTIAL_REFUNDED");
        sale.setId(4L);
        sale.setMerchantId(9L);
        sale.setShopOrderId(1L);
        sale.setLocationId(2L);
        sale.setAfterSaleNo("202612171234567890");
        sale.setType(AfterSaleType.REFUND_ONLY);
        sale.setStatus(AfterSaleStatus.REFUNDED);
        sale.setRefundedAt(LocalDateTime.of(2026, 12, 17, 10, 0));
        sale.setRefundAmount(1L);
        when(orders.selectShopOrderByIdForUpdate(1)).thenReturn(shop);
        when(orders.selectItemsByShopIdForUpdate(1, 2)).thenReturn(List.of(item));
        when(sales.selectForUpdate(4, 1, 2)).thenReturn(sale);
    }

    @ParameterizedTest
    @CsvSource({"1,0.01", "100,1.00", "2990,29.90", "9223372036854775807,92233720368547758.07"})
    void formatsCashExactly(long cash, String amount) {
        sale.setRefundAmount(cash);
        item.setRefundedAmount(cash);
        when(customers.findNotificationPhone(3)).thenReturn(Optional.of("13800000001"));
        publish();
        verify(publisher).publish("refund-succeeded:9:4", "13800000001", REFUND_SUCCEEDED, Map.of("amount", amount));
    }

    @ParameterizedTest
    @EnumSource(value = AfterSaleStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "REFUNDED")
    void rejectsUnsuccessfulSale(AfterSaleStatus status) {
        sale.setStatus(status);
        reject();
    }

    @Test
    void rejectsMissingRefundTime() {
        sale.setRefundedAt(null);
        reject();
    }

    @Test
    void rejectsStaleItemEvenWhenShopStatusMatches() {
        item.setRefundedQuantity(0);
        reject();
    }

    @Test
    void skipsZeroCashBeforeReadingPhone() {
        sale.setRefundAmount(0L);
        item.setRefundedAmount(0L);
        publish();
        verifyNoInteractions(customers, publisher);
    }

    @Test
    void propagatesRegistrationFailure() {
        when(customers.findNotificationPhone(3)).thenReturn(Optional.of("13800000001"));
        var failure = new IllegalStateException("登记失败");
        when(publisher.publish("refund-succeeded:9:4", "13800000001", REFUND_SUCCEEDED, Map.of("amount", "0.01")))
                .thenThrow(failure);
        assertThatThrownBy(this::publish).isSameAs(failure);
    }

    private void reject() {
        assertThatThrownBy(this::publish).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
        verifyNoInteractions(customers, publisher);
    }

    private void publish() {
        var progress = new AfterSaleProgressBO(1, sale.getRefundAmount(), 0, 0, 0, 0);
        when(afterSales.lockAndReview(1, 2, 3)).thenReturn(
                new AfterSaleReviewBO(progress, Map.of(11L, progress), 0, 0));
        MerchantContext.runAs(9L, () -> service.publishSucceeded(1, 2, 3, 4));
    }
}
