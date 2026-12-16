package com.chainstore.order.convert;

import static com.chainstore.order.convert.OrderPromotionConvert.memberCouponId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.order.api.OrderErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

class OrderPromotionConvertTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void readsOnlyTheLockedInstanceEvenWhenDiscountIsZero() {
        assertThat(memberCouponId(json, """
                {"memberCouponId":"9223372036854775807","couponAmount":0,"templateId":1}
                """)).isEqualTo(Long.MAX_VALUE);
        assertThat(memberCouponId(json, "{\"memberCouponId\":9007199254740993}")).isEqualTo(9007199254740993L);
        assertThat(memberCouponId(json, null)).isNull();
        assertThat(memberCouponId(json, "{\"fullReductionAmount\":10}")).isNull();
        assertThat(memberCouponId(json, "{\"memberCouponId\":null,\"couponAmount\":0}")).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{", "[]", "{\"couponAmount\":1}", "{\"memberCouponId\":\"\"}",
            "{\"memberCouponId\":0}", "{\"memberCouponId\":-1}", "{\"memberCouponId\":1.5}",
            "{\"memberCouponId\":9223372036854775808}"})
    void malformedSnapshotMustNotSilentlySkipOrMisrouteRelease(String detail) {
        assertThatThrownBy(() -> memberCouponId(json, detail)).isInstanceOfSatisfying(BizException.class,
                error -> assertThat(error.errorCode()).isEqualTo(OrderErrorCode.ORDER_STATUS_CONFLICT));
    }
}
