package com.chainstore.payment.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PaymentErrorCodeTest {

    @Test
    void paymentErrorCodesAreUniqueAndInModule18() {
        assertThat(PaymentErrorCode.values()).extracting(PaymentErrorCode::code).doesNotHaveDuplicates();
        for (PaymentErrorCode error : PaymentErrorCode.values()) {
            assertThat(error.code() / 1000).isIn(180, 182, 183, 189);
            assertThat(error.httpStatus()).isEqualTo(200);
            assertThat(error.msg()).isNotBlank();
        }
        assertThat(PaymentErrorCode.INVALID_RETURN_URL.code()).isEqualTo(180003);
        assertThat(PaymentErrorCode.SUB_MERCHANT_NOT_CONFIGURED.code()).isEqualTo(182001);
        assertThat(PaymentErrorCode.PAYMENT_AMOUNT_MISMATCH.code()).isEqualTo(182002);
        assertThat(PaymentErrorCode.PAYMENT_NOT_FOUND.code()).isEqualTo(183005);
    }
}
