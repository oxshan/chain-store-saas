package com.chainstore.auth.convert;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CustomerConvertTest {

    @Test
    void phoneIsMaskedKeepingFirstThreeAndLastFour() {
        assertThat(CustomerConvert.maskPhone("13812348821")).isEqualTo("138****8821");
        assertThat(CustomerConvert.maskPhone("1234567")).isEqualTo("123****4567");
        assertThat(CustomerConvert.maskPhone("123456")).isEqualTo("****");
        assertThat(CustomerConvert.maskPhone(null)).isEqualTo("****");
    }
}
