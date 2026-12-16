package com.chainstore.order.convert;

import com.chainstore.common.error.BizException;
import com.chainstore.order.api.OrderErrorCode;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class OrderPromotionConvert {

    public static Long memberCouponId(JsonMapper json, String promotionDetail) {
        if (promotionDetail == null) {
            return null;
        }
        try {
            JsonNode detail = json.readTree(promotionDetail);
            if (!detail.isObject()) {
                throw new BizException(OrderErrorCode.ORDER_STATUS_CONFLICT);
            }
            JsonNode coupon = detail.get("memberCouponId");
            if (coupon == null || coupon.isNull()) {
                JsonNode amount = detail.get("couponAmount");
                if (amount == null || (amount.isIntegralNumber() && amount.canConvertToLong() && amount.longValue() == 0)) {
                    return null;
                }
                throw new BizException(OrderErrorCode.ORDER_STATUS_CONFLICT);
            }
            if (coupon.isIntegralNumber() || coupon.isString()) {
                long id = Long.parseLong(coupon.asString());
                if (id > 0) {
                    return id;
                }
            }
            throw new BizException(OrderErrorCode.ORDER_STATUS_CONFLICT);
        } catch (JacksonException | NumberFormatException exception) {
            throw BizException.withCause(OrderErrorCode.ORDER_STATUS_CONFLICT, exception);
        }
    }
}
