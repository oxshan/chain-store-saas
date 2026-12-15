package com.chainstore.marketing.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.marketing.api.MarketingErrorCode;
import com.chainstore.marketing.api.dto.ApplicableCouponDTO;
import com.chainstore.marketing.api.dto.CouponQuoteDTO;
import com.chainstore.marketing.api.dto.FullReductionHitDTO;
import com.chainstore.marketing.api.dto.FullReductionQuoteDTO;
import com.chainstore.marketing.api.dto.LineDiscountDTO;
import com.chainstore.marketing.api.dto.PricingItemAfterFullReductionDTO;
import com.chainstore.marketing.api.dto.PricingItemDTO;
import com.chainstore.marketing.bo.FullReductionTierBO;
import com.chainstore.marketing.convert.FullReductionConvert;
import com.chainstore.marketing.enums.CouponType;
import com.chainstore.marketing.enums.MemberCouponStatus;
import com.chainstore.marketing.enums.ScopeTargetType;
import com.chainstore.marketing.enums.ScopeType;
import com.chainstore.marketing.mapper.CouponScopeRelationMapper;
import com.chainstore.marketing.mapper.CouponTemplateMapper;
import com.chainstore.marketing.mapper.FullReductionMapper;
import com.chainstore.marketing.mapper.FullReductionScopeRelationMapper;
import com.chainstore.marketing.mapper.MemberCouponMapper;
import com.chainstore.marketing.model.CouponScopeRelation;
import com.chainstore.marketing.model.CouponTemplate;
import com.chainstore.marketing.model.FullReduction;
import com.chainstore.marketing.model.FullReductionScopeRelation;
import com.chainstore.marketing.model.MemberCoupon;
import com.chainstore.marketing.service.MarketingPricingService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Service
public class MarketingPricingServiceImpl implements MarketingPricingService {

    private final FullReductionMapper fullReductionMapper;
    private final FullReductionScopeRelationMapper fullReductionScopeMapper;
    private final MemberCouponMapper memberCouponMapper;
    private final CouponTemplateMapper templateMapper;
    private final CouponScopeRelationMapper couponScopeMapper;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public MarketingPricingServiceImpl(
            FullReductionMapper fullReductionMapper,
            FullReductionScopeRelationMapper fullReductionScopeMapper,
            MemberCouponMapper memberCouponMapper,
            CouponTemplateMapper templateMapper,
            CouponScopeRelationMapper couponScopeMapper,
            JsonMapper jsonMapper,
            Clock clock) {
        this.fullReductionMapper = fullReductionMapper;
        this.fullReductionScopeMapper = fullReductionScopeMapper;
        this.memberCouponMapper = memberCouponMapper;
        this.templateMapper = templateMapper;
        this.couponScopeMapper = couponScopeMapper;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Override
    public FullReductionQuoteDTO quoteFullReduction(long storeId, List<PricingItemDTO> items) {
        if (items == null || items.isEmpty()) {
            return FullReductionQuoteDTO.builder()
                    .totalDiscountAmount(0L)
                    .hits(List.of())
                    .itemDiscounts(List.of())
                    .build();
        }
        for (PricingItemDTO item : items) {
            if (item == null || item.getLineAmount() < 0) {
                throw new BizException(MarketingErrorCode.PRICING_PARAM_INVALID, "商品行金额不能为负数");
            }
        }

        long[] perItemDiscount = new long[items.size()];
        LocalDateTime now = LocalDateTime.now(clock);
        List<FullReduction> activeActivities = fullReductionMapper.selectActiveAt(now);
        if (activeActivities.isEmpty()) {
            return buildFullReductionQuote(items, 0L, List.of(), perItemDiscount);
        }

        List<Long> activityIds = activeActivities.stream().map(FullReduction::getId).toList();
        Map<Long, List<FullReductionScopeRelation>> scopeMap = fullReductionScopeMapper
                .selectByActivityIds(activityIds).stream()
                .collect(Collectors.groupingBy(FullReductionScopeRelation::getActivityId));

        long totalDiscount = 0L;
        List<FullReductionHitDTO> hits = new ArrayList<>();
        boolean[] itemClaimed = new boolean[items.size()];

        for (FullReduction activity : activeActivities) {
            List<FullReductionScopeRelation> scopes = scopeMap.getOrDefault(activity.getId(), List.of());
            if (!matchesStoreScope(activity.getStoreScope(), scopes, storeId)) {
                continue;
            }
            Set<Long> productIds = extractProductIds(scopes);
            boolean allProducts = ScopeType.ALL.name().equals(activity.getProductScope());

            List<Integer> matchedIndices = new ArrayList<>();
            long groupSubtotal = 0L;
            for (int i = 0; i < items.size(); i++) {
                if (itemClaimed[i]) {
                    continue;
                }
                PricingItemDTO item = items.get(i);
                if (allProducts || productIds.contains(item.getHqProductId())) {
                    matchedIndices.add(i);
                    groupSubtotal = Math.addExact(groupSubtotal, item.getLineAmount());
                }
            }
            if (matchedIndices.isEmpty() || groupSubtotal <= 0) {
                continue;
            }

            List<FullReductionTierBO> tiers = FullReductionConvert.parseTiers(activity.getTiers(), jsonMapper);
            Optional<FullReductionTierBO> hitOpt = MarketingCalculator.matchHighestTier(groupSubtotal, tiers);
            if (hitOpt.isEmpty()) {
                continue;
            }
            FullReductionTierBO hit = hitOpt.get();
            long reduce = MarketingCalculator.calculateFullReductionAmount(groupSubtotal, hit);
            if (reduce <= 0) {
                continue;
            }

            long[] groupAmounts = new long[matchedIndices.size()];
            for (int k = 0; k < matchedIndices.size(); k++) {
                int idx = matchedIndices.get(k);
                groupAmounts[k] = items.get(idx).getLineAmount();
                itemClaimed[idx] = true;
            }
            long[] allocated = MarketingCalculator.allocateProportionally(groupAmounts, reduce);
            for (int k = 0; k < matchedIndices.size(); k++) {
                perItemDiscount[matchedIndices.get(k)] = allocated[k];
            }

            totalDiscount = Math.addExact(totalDiscount, reduce);
            hits.add(FullReductionHitDTO.builder()
                    .activityId(activity.getId())
                    .activityName(activity.getName())
                    .thresholdAmount(hit.getThreshold())
                    .discountAmount(reduce)
                    .build());
        }

        return buildFullReductionQuote(items, totalDiscount, hits, perItemDiscount);
    }

    @Override
    public List<ApplicableCouponDTO> listApplicableCoupons(
            long customerId, long storeId, List<PricingItemAfterFullReductionDTO> items) {
        List<PricingItemAfterFullReductionDTO> safeItems = validateAfterItems(items);
        LocalDateTime now = LocalDateTime.now(clock);
        List<MemberCoupon> coupons = memberCouponMapper.selectUnusedValidByCustomer(customerId, now);
        if (coupons.isEmpty()) {
            return List.of();
        }

        Set<Long> templateIds = coupons.stream().map(MemberCoupon::getTemplateId).collect(Collectors.toSet());
        Map<Long, CouponTemplate> templateMap = templateMapper.selectByIdList(templateIds).stream()
                .collect(Collectors.toMap(CouponTemplate::getId, Function.identity()));
        Map<Long, List<CouponScopeRelation>> scopeMap = couponScopeMapper.selectByTemplateIds(templateIds).stream()
                .collect(Collectors.groupingBy(CouponScopeRelation::getTemplateId));

        List<ApplicableCouponDTO> result = new ArrayList<>(coupons.size());
        for (MemberCoupon coupon : coupons) {
            CouponTemplate template = templateMap.get(coupon.getTemplateId());
            if (template == null) {
                continue;
            }
            List<CouponScopeRelation> scopes = scopeMap.getOrDefault(template.getId(), List.of());
            CouponEvaluation eval = evaluateCoupon(coupon, template, scopes, storeId, safeItems, now);
            result.add(ApplicableCouponDTO.builder()
                    .memberCouponId(coupon.getId())
                    .templateId(template.getId())
                    .name(template.getName())
                    .type(template.getType())
                    .thresholdAmount(template.getThresholdAmount())
                    .discountAmount(template.getDiscountAmount())
                    .discountRate(template.getDiscountRate())
                    .maxDiscountAmount(template.getMaxDiscountAmount())
                    .validStart(coupon.getValidStart())
                    .validEnd(coupon.getValidEnd())
                    .usable(eval.usable())
                    .estimatedDiscountAmount(eval.discountAmount())
                    .unusableReason(eval.unusableReason())
                    .build());
        }

        result.sort(Comparator.comparing(ApplicableCouponDTO::isUsable).reversed()
                .thenComparing(Comparator.comparingLong(ApplicableCouponDTO::getEstimatedDiscountAmount).reversed())
                .thenComparing(ApplicableCouponDTO::getValidEnd)
                .thenComparingLong(ApplicableCouponDTO::getMemberCouponId));
        return result;
    }

    @Override
    public CouponQuoteDTO quoteCoupon(
            long customerId, long storeId, long memberCouponId, List<PricingItemAfterFullReductionDTO> items) {
        List<PricingItemAfterFullReductionDTO> safeItems = validateAfterItems(items);
        MemberCoupon coupon = memberCouponMapper.selectById(memberCouponId);
        if (coupon == null || !Long.valueOf(customerId).equals(coupon.getCustomerId())) {
            throw new BizException(MarketingErrorCode.MEMBER_COUPON_NOT_FOUND);
        }
        CouponTemplate template = templateMapper.selectById(coupon.getTemplateId());
        if (template == null) {
            throw new BizException(MarketingErrorCode.COUPON_TEMPLATE_NOT_FOUND);
        }
        List<CouponScopeRelation> scopes = couponScopeMapper.selectByTemplateId(template.getId());
        LocalDateTime now = LocalDateTime.now(clock);

        CouponEvaluation eval = evaluateCoupon(coupon, template, scopes, storeId, safeItems, now);
        if (!eval.usable()) {
            throw new BizException(MarketingErrorCode.COUPON_NOT_USABLE, eval.unusableReason());
        }

        long[] perItemDiscount = new long[safeItems.size()];
        if (eval.discountAmount() > 0 && !eval.matchedIndices().isEmpty()) {
            long[] applicableAmounts = new long[eval.matchedIndices().size()];
            for (int k = 0; k < eval.matchedIndices().size(); k++) {
                applicableAmounts[k] = safeItems.get(eval.matchedIndices().get(k)).getPayableAmount();
            }
            long[] allocated = MarketingCalculator.allocateProportionally(applicableAmounts, eval.discountAmount());
            for (int k = 0; k < eval.matchedIndices().size(); k++) {
                perItemDiscount[eval.matchedIndices().get(k)] = allocated[k];
            }
        }

        List<LineDiscountDTO> lineDiscounts = new ArrayList<>(safeItems.size());
        for (int i = 0; i < safeItems.size(); i++) {
            PricingItemAfterFullReductionDTO item = safeItems.get(i);
            lineDiscounts.add(LineDiscountDTO.builder()
                    .itemIndex(i)
                    .hqProductId(item.getHqProductId())
                    .skuId(item.getSkuId())
                    .discountAmount(perItemDiscount[i])
                    .build());
        }

        return CouponQuoteDTO.builder()
                .memberCouponId(coupon.getId())
                .templateId(template.getId())
                .templateName(template.getName())
                .discountAmount(eval.discountAmount())
                .itemDiscounts(lineDiscounts)
                .build();
    }

    private CouponEvaluation evaluateCoupon(
            MemberCoupon coupon,
            CouponTemplate template,
            List<CouponScopeRelation> scopes,
            long storeId,
            List<PricingItemAfterFullReductionDTO> items,
            LocalDateTime now) {
        if (!MemberCouponStatus.UNUSED.name().equals(coupon.getStatus())) {
            return CouponEvaluation.unusable("优惠券当前状态不可用");
        }
        if (now.isBefore(coupon.getValidStart())) {
            return CouponEvaluation.unusable("优惠券尚未到生效时间");
        }
        if (now.isAfter(coupon.getValidEnd())) {
            return CouponEvaluation.unusable("优惠券已过期");
        }
        if (!matchesCouponStoreScope(template.getStoreScope(), scopes, storeId)) {
            return CouponEvaluation.unusable("当前门店不可用");
        }

        boolean allProducts = ScopeType.ALL.name().equals(template.getProductScope());
        Set<Long> productIds = scopes.stream()
                .filter(s -> ScopeTargetType.PRODUCT.name().equals(s.getScopeType()))
                .map(CouponScopeRelation::getTargetId)
                .collect(Collectors.toSet());

        List<Integer> matchedIndices = new ArrayList<>();
        long applicableSubtotal = 0L;
        for (int i = 0; i < items.size(); i++) {
            PricingItemAfterFullReductionDTO item = items.get(i);
            if (allProducts || productIds.contains(item.getHqProductId())) {
                matchedIndices.add(i);
                applicableSubtotal = Math.addExact(applicableSubtotal, item.getPayableAmount());
            }
        }
        if (matchedIndices.isEmpty()) {
            return CouponEvaluation.unusable("所选商品不在优惠券适用范围内");
        }
        if (applicableSubtotal < template.getThresholdAmount()) {
            return CouponEvaluation.unusable("未达到使用门槛");
        }

        long discount = MarketingCalculator.calculateCouponDiscount(
                CouponType.valueOf(template.getType()),
                applicableSubtotal,
                template.getThresholdAmount(),
                template.getDiscountAmount(),
                template.getDiscountRate(),
                template.getMaxDiscountAmount());
        return new CouponEvaluation(true, discount, null, matchedIndices);
    }

    private List<PricingItemAfterFullReductionDTO> validateAfterItems(List<PricingItemAfterFullReductionDTO> items) {
        if (items == null) {
            return List.of();
        }
        for (PricingItemAfterFullReductionDTO item : items) {
            if (item == null || item.getPayableAmount() < 0) {
                throw new BizException(MarketingErrorCode.PRICING_PARAM_INVALID, "商品行金额不能为负数");
            }
        }
        return items;
    }

    private static boolean matchesStoreScope(
            String storeScope, List<FullReductionScopeRelation> scopes, long storeId) {
        if (ScopeType.ALL.name().equals(storeScope)) {
            return true;
        }
        return scopes.stream()
                .filter(s -> ScopeTargetType.STORE.name().equals(s.getScopeType()))
                .anyMatch(s -> Long.valueOf(storeId).equals(s.getTargetId()));
    }

    private static boolean matchesCouponStoreScope(
            String storeScope, List<CouponScopeRelation> scopes, long storeId) {
        if (ScopeType.ALL.name().equals(storeScope)) {
            return true;
        }
        return scopes.stream()
                .filter(s -> ScopeTargetType.STORE.name().equals(s.getScopeType()))
                .anyMatch(s -> Long.valueOf(storeId).equals(s.getTargetId()));
    }

    private static Set<Long> extractProductIds(List<FullReductionScopeRelation> scopes) {
        return scopes.stream()
                .filter(s -> ScopeTargetType.PRODUCT.name().equals(s.getScopeType()))
                .map(FullReductionScopeRelation::getTargetId)
                .collect(Collectors.toSet());
    }

    private static FullReductionQuoteDTO buildFullReductionQuote(
            List<PricingItemDTO> items,
            long totalDiscount,
            List<FullReductionHitDTO> hits,
            long[] perItemDiscount) {
        List<LineDiscountDTO> lineDiscounts = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            PricingItemDTO item = items.get(i);
            lineDiscounts.add(LineDiscountDTO.builder()
                    .itemIndex(i)
                    .hqProductId(item.getHqProductId())
                    .skuId(item.getSkuId())
                    .discountAmount(perItemDiscount[i])
                    .build());
        }
        return FullReductionQuoteDTO.builder()
                .totalDiscountAmount(totalDiscount)
                .hits(hits)
                .itemDiscounts(lineDiscounts)
                .build();
    }

    private record CouponEvaluation(
            boolean usable, long discountAmount, String unusableReason, List<Integer> matchedIndices) {
        static CouponEvaluation unusable(String reason) {
            return new CouponEvaluation(false, 0L, reason, List.of());
        }
    }
}
