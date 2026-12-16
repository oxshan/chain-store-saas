package com.chainstore.order.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.marketing.api.dto.FullReductionHitDTO;
import com.chainstore.order.api.OrderErrorCode;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

final class OrderPromotionSnapshot {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ObjectNode detail = JSON.createObjectNode();
    private final long promotionAmount;

    OrderPromotionSnapshot(List<FullReductionHitDTO> hits, long fullReductionAmount, Long memberCouponId,
            long couponAmount) {
        if (hits == null || fullReductionAmount < 0 || couponAmount < 0
                || (memberCouponId == null ? couponAmount != 0 : memberCouponId <= 0)
                || couponAmount > Long.MAX_VALUE - fullReductionAmount) {
            throw new BizException(OrderErrorCode.QUOTE_INVALID);
        }
        ArrayNode reductions = detail.putArray("fullReductions");
        Set<Long> activities = new HashSet<>();
        long remaining = fullReductionAmount;
        for (FullReductionHitDTO hit : hits) {
            if (hit == null || hit.getActivityId() <= 0 || !activities.add(hit.getActivityId())
                    || hit.getDiscountAmount() <= 0 || hit.getDiscountAmount() > remaining) {
                throw new BizException(OrderErrorCode.QUOTE_INVALID);
            }
            remaining -= hit.getDiscountAmount();
            reductions.addObject().put("activityId", Long.toString(hit.getActivityId()))
                    .put("discountAmount", hit.getDiscountAmount());
        }
        if (remaining != 0) {
            throw new BizException(OrderErrorCode.QUOTE_INVALID);
        }
        detail.put("fullReductionAmount", fullReductionAmount);
        detail.put("memberCouponId", memberCouponId == null ? null : memberCouponId.toString());
        detail.put("couponAmount", couponAmount);
        promotionAmount = fullReductionAmount + couponAmount;
    }

    String toJson(long shopPromotionAmount) {
        if (promotionAmount != shopPromotionAmount) {
            throw new BizException(OrderErrorCode.QUOTE_INVALID);
        }
        return JSON.writeValueAsString(detail);
    }
}
