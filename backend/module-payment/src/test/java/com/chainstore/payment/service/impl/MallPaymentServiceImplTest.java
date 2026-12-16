package com.chainstore.payment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.convert.PaymentConvert;
import com.chainstore.payment.enums.PaymentPollState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MallPaymentServiceImplTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "/s/demo",
        "/s/demo/",
        "/s/demo/orders/123456/pay-result",
        "/s/demo/orders/123456/pay-result?from=cashier",
        "/s/demo?tab=orders",
        "/s/demo#top"
    })
    void acceptsValidSameShopReturnUrls(String returnUrl) {
        assertThat(MallPaymentServiceImpl.validateReturnUrl("demo", returnUrl)).isEqualTo(returnUrl);
    }

    @Test
    void blankReturnUrlReturnsNull() {
        assertThat(MallPaymentServiceImpl.validateReturnUrl("demo", null)).isNull();
        assertThat(MallPaymentServiceImpl.validateReturnUrl("demo", "   ")).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "https://evil.com/s/demo",
        "http://localhost:8080/s/demo",
        "//evil.com/s/demo",
        "/s/other/orders/1/pay-result",
        "/s/demo2/orders/1/pay-result",
        "/s/demo/../other/orders",
        "/s/demo//orders",
        "/s/demo\\orders",
        "/s/demo@evil.com",
        "javascript:alert(1)",
        "/s/demo\r\nSet-Cookie:a=b"
    })
    void rejectsOpenRedirectReturnUrls(String returnUrl) {
        assertThatThrownBy(() -> MallPaymentServiceImpl.validateReturnUrl("demo", returnUrl))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(PaymentErrorCode.INVALID_RETURN_URL));
    }

    @Test
    void appendsReturnUrlPreservingExistingQueryString() {
        assertThat(MallPaymentServiceImpl.appendReturnUrl(
                "http://localhost:8091/mock/cashier?pay_no=P1", "/s/demo/orders/1/pay-result"))
                .isEqualTo("http://localhost:8091/mock/cashier?pay_no=P1&redirect_url=%2Fs%2Fdemo%2Forders%2F1%2Fpay-result");

        assertThat(MallPaymentServiceImpl.appendReturnUrl(
                "http://localhost:8091/mock/cashier", "/s/demo/orders/1/pay-result"))
                .isEqualTo("http://localhost:8091/mock/cashier?redirect_url=%2Fs%2Fdemo%2Forders%2F1%2Fpay-result");

        assertThat(MallPaymentServiceImpl.appendReturnUrl("http://localhost:8091/mock/cashier?a=1", null))
                .isEqualTo("http://localhost:8091/mock/cashier?a=1");
    }

    @Test
    void mapsOrderStatusToPollState() {
        assertThat(PaymentConvert.toPollState(OrderStatus.CREATED)).isEqualTo(PaymentPollState.PENDING);
        assertThat(PaymentConvert.toPollState(OrderStatus.PAID)).isEqualTo(PaymentPollState.SUCCESS);
        assertThat(PaymentConvert.toPollState(OrderStatus.SHIPPED)).isEqualTo(PaymentPollState.SUCCESS);
        assertThat(PaymentConvert.toPollState(OrderStatus.COMPLETED)).isEqualTo(PaymentPollState.SUCCESS);
        assertThat(PaymentConvert.toPollState(OrderStatus.CANCELED)).isEqualTo(PaymentPollState.CLOSED);
        assertThat(PaymentConvert.toPollState(OrderStatus.CLOSED)).isEqualTo(PaymentPollState.CLOSED);
    }
}
