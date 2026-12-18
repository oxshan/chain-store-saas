package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.order.model.Order;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ZeroRefundSettlementServiceImplTest {

    @ParameterizedTest
    @CsvSource({"0,1", "1,0", "1,1", ",0", "0,", "-1,0", "0,-1"})
    void bothLevelsMustHaveVerifiedZeroCash(Long shopAmount, Long payAmount) {
        var shop = new Order();
        shop.setPayAmount(shopAmount);
        var pay = new Order();
        pay.setPayAmount(payAmount);
        assertThatThrownBy(() -> ZeroRefundSettlementServiceImpl.requireZeroPayment(shop, pay))
                .isInstanceOf(BizException.class);
    }
}
