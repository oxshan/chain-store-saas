package com.chainstore.marketing.convert;

import com.chainstore.marketing.dto.CouponTemplateRspDTO;
import com.chainstore.marketing.dto.MallCouponTemplateRspDTO;
import com.chainstore.marketing.dto.MallMemberCouponRspDTO;
import com.chainstore.marketing.enums.MemberCouponStatus;
import com.chainstore.marketing.enums.ScopeTargetType;
import com.chainstore.marketing.model.CouponScopeRelation;
import com.chainstore.marketing.model.CouponTemplate;
import com.chainstore.marketing.model.MemberCoupon;
import java.time.LocalDateTime;
import java.util.List;

/** 优惠券模型与 DTO 转换。 */
public final class CouponConvert {

    private CouponConvert() {
    }

    public static CouponTemplateRspDTO toRsp(CouponTemplate entity, List<CouponScopeRelation> scopes) {
        List<Long> storeIds = scopes == null ? List.of() : scopes.stream()
                .filter(s -> ScopeTargetType.STORE.name().equals(s.getScopeType()))
                .map(CouponScopeRelation::getTargetId)
                .toList();
        List<Long> productIds = scopes == null ? List.of() : scopes.stream()
                .filter(s -> ScopeTargetType.PRODUCT.name().equals(s.getScopeType()))
                .map(CouponScopeRelation::getTargetId)
                .toList();
        return CouponTemplateRspDTO.builder()
                .id(entity.getId())
                .name(entity.getName())
                .type(entity.getType())
                .thresholdAmount(entity.getThresholdAmount())
                .discountAmount(entity.getDiscountAmount())
                .discountRate(entity.getDiscountRate())
                .maxDiscountAmount(entity.getMaxDiscountAmount())
                .storeScope(entity.getStoreScope())
                .storeIds(storeIds)
                .productScope(entity.getProductScope())
                .productIds(productIds)
                .validType(entity.getValidType())
                .validStart(entity.getValidStart())
                .validEnd(entity.getValidEnd())
                .validDays(entity.getValidDays())
                .totalQty(entity.getTotalQty())
                .issuedQty(entity.getIssuedQty())
                .perCustomerLimit(entity.getPerCustomerLimit())
                .status(entity.getStatus())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public static MallCouponTemplateRspDTO toMallTemplateRsp(CouponTemplate entity, int claimedCount) {
        boolean hasStock = entity.getIssuedQty() < entity.getTotalQty();
        boolean underLimit = claimedCount < entity.getPerCustomerLimit();
        return MallCouponTemplateRspDTO.builder()
                .id(entity.getId())
                .name(entity.getName())
                .type(entity.getType())
                .thresholdAmount(entity.getThresholdAmount())
                .discountAmount(entity.getDiscountAmount())
                .discountRate(entity.getDiscountRate())
                .maxDiscountAmount(entity.getMaxDiscountAmount())
                .storeScope(entity.getStoreScope())
                .productScope(entity.getProductScope())
                .validType(entity.getValidType())
                .validStart(entity.getValidStart())
                .validEnd(entity.getValidEnd())
                .validDays(entity.getValidDays())
                .totalQty(entity.getTotalQty())
                .issuedQty(entity.getIssuedQty())
                .perCustomerLimit(entity.getPerCustomerLimit())
                .claimedCount(claimedCount)
                .claimable(hasStock && underLimit)
                .build();
    }

    public static MallMemberCouponRspDTO toMallMemberCouponRsp(
            MemberCoupon coupon, CouponTemplate template, LocalDateTime now) {
        String displayStatus = coupon.getStatus();
        if (MemberCouponStatus.UNUSED.name().equals(displayStatus) && coupon.getValidEnd().isBefore(now)) {
            displayStatus = MemberCouponStatus.EXPIRED.name();
        }
        return MallMemberCouponRspDTO.builder()
                .id(coupon.getId())
                .templateId(coupon.getTemplateId())
                .name(template == null ? null : template.getName())
                .type(template == null ? null : template.getType())
                .thresholdAmount(template == null ? null : template.getThresholdAmount())
                .discountAmount(template == null ? null : template.getDiscountAmount())
                .discountRate(template == null ? null : template.getDiscountRate())
                .maxDiscountAmount(template == null ? null : template.getMaxDiscountAmount())
                .storeScope(template == null ? null : template.getStoreScope())
                .productScope(template == null ? null : template.getProductScope())
                .status(displayStatus)
                .validStart(coupon.getValidStart())
                .validEnd(coupon.getValidEnd())
                .usedAt(coupon.getUsedAt())
                .claimedAt(coupon.getCreatedAt())
                .build();
    }
}
