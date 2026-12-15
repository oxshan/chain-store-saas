package com.chainstore.marketing.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.web.CursorCodec;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.marketing.api.MarketingErrorCode;
import com.chainstore.marketing.bo.MemberCouponCursorBO;
import com.chainstore.marketing.convert.CouponConvert;
import com.chainstore.marketing.convert.FullReductionConvert;
import com.chainstore.marketing.dto.MallCouponTemplateRspDTO;
import com.chainstore.marketing.dto.MallFullReductionRspDTO;
import com.chainstore.marketing.dto.MallMemberCouponQueryReqDTO;
import com.chainstore.marketing.dto.MallMemberCouponRspDTO;
import com.chainstore.marketing.enums.ActivityStatus;
import com.chainstore.marketing.enums.MemberCouponStatus;
import com.chainstore.marketing.enums.ScopeTargetType;
import com.chainstore.marketing.enums.ScopeType;
import com.chainstore.marketing.enums.ValidType;
import com.chainstore.marketing.mapper.CouponTemplateMapper;
import com.chainstore.marketing.mapper.FullReductionMapper;
import com.chainstore.marketing.mapper.FullReductionScopeRelationMapper;
import com.chainstore.marketing.mapper.MemberCouponMapper;
import com.chainstore.marketing.model.CouponTemplate;
import com.chainstore.marketing.model.FullReduction;
import com.chainstore.marketing.model.FullReductionScopeRelation;
import com.chainstore.marketing.model.MemberCoupon;
import com.chainstore.marketing.service.MallMarketingService;
import com.chainstore.member.api.MemberApi;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.api.ShopDirectory;
import com.chainstore.platform.api.ShopRef;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Service
public class MallMarketingServiceImpl implements MallMarketingService {

    private static final Set<String> ALLOWED_TABS = Set.of("UNUSED", "USED", "EXPIRED");

    private final ShopDirectory shopDirectory;
    private final MemberApi memberApi;
    private final CouponTemplateMapper templateMapper;
    private final MemberCouponMapper memberCouponMapper;
    private final FullReductionMapper fullReductionMapper;
    private final FullReductionScopeRelationMapper fullReductionScopeMapper;
    private final TransactionTemplate transactionTemplate;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public MallMarketingServiceImpl(
            ShopDirectory shopDirectory,
            MemberApi memberApi,
            CouponTemplateMapper templateMapper,
            MemberCouponMapper memberCouponMapper,
            FullReductionMapper fullReductionMapper,
            FullReductionScopeRelationMapper fullReductionScopeMapper,
            TransactionTemplate transactionTemplate,
            JsonMapper jsonMapper,
            Clock clock) {
        this.shopDirectory = shopDirectory;
        this.memberApi = memberApi;
        this.templateMapper = templateMapper;
        this.memberCouponMapper = memberCouponMapper;
        this.fullReductionMapper = fullReductionMapper;
        this.fullReductionScopeMapper = fullReductionScopeMapper;
        this.transactionTemplate = transactionTemplate;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Override
    public List<MallCouponTemplateRspDTO> listClaimableCoupons(String shopCode, Long customerId) {
        ShopRef shop = requireActiveShop(shopCode);
        LocalDateTime now = LocalDateTime.now(clock);
        return MerchantContext.callAs(shop.merchantId(), () -> {
            List<CouponTemplate> templates = templateMapper.selectClaimable(now);
            if (templates.isEmpty()) {
                return List.of();
            }
            Map<Long, Long> claimedCountMap = Map.of();
            if (customerId != null) {
                List<Long> templateIds = templates.stream().map(CouponTemplate::getId).toList();
                claimedCountMap = memberCouponMapper.selectByCustomerAndTemplateIds(customerId, templateIds).stream()
                        .collect(Collectors.groupingBy(MemberCoupon::getTemplateId, Collectors.counting()));
            }
            Map<Long, Long> counts = claimedCountMap;
            return templates.stream()
                    .map(t -> CouponConvert.toMallTemplateRsp(t, counts.getOrDefault(t.getId(), 0L).intValue()))
                    .toList();
        });
    }

    /**
     * 领取优惠券。
     * <ul>
     *   <li>RELATIVE 有效期：从领取时刻起精确 {@code now.plusDays(validDays)}。</li>
     *   <li>FIXED 有效期：沿用模板的 {@code validStart} / {@code validEnd}。</li>
     * </ul>
     */
    @Override
    public MallMemberCouponRspDTO claimCoupon(String shopCode, long customerId, long templateId) {
        ShopRef shop = requireActiveShop(shopCode);
        return MerchantContext.callAs(shop.merchantId(), () -> transactionTemplate.execute(status -> {
            LocalDateTime now = LocalDateTime.now(clock);
            CouponTemplate template = templateMapper.selectByIdForUpdate(templateId);
            if (template == null) {
                throw new BizException(MarketingErrorCode.COUPON_TEMPLATE_NOT_FOUND);
            }
            if (!ActivityStatus.ACTIVE.name().equals(template.getStatus())) {
                throw new BizException(MarketingErrorCode.COUPON_TEMPLATE_STOPPED);
            }
            if (ValidType.FIXED.name().equals(template.getValidType()) && now.isAfter(template.getValidEnd())) {
                throw new BizException(MarketingErrorCode.COUPON_TEMPLATE_EXPIRED);
            }

            int claimed = memberCouponMapper.countByTemplateAndCustomer(templateId, customerId);
            if (claimed >= template.getPerCustomerLimit()) {
                throw new BizException(MarketingErrorCode.COUPON_LIMIT_EXCEEDED);
            }

            int updated = templateMapper.incrementIssuedQty(templateId, now);
            if (updated == 0) {
                throw new BizException(MarketingErrorCode.COUPON_OUT_OF_STOCK);
            }

            long memberId = memberApi.ensureMember(customerId);

            LocalDateTime validStart;
            LocalDateTime validEnd;
            if (ValidType.FIXED.name().equals(template.getValidType())) {
                validStart = template.getValidStart();
                validEnd = template.getValidEnd();
            } else {
                validStart = now;
                validEnd = now.plusDays(template.getValidDays());
            }

            MemberCoupon coupon = new MemberCoupon();
            coupon.setTemplateId(templateId);
            coupon.setCustomerId(customerId);
            coupon.setMemberId(memberId);
            coupon.setStatus(MemberCouponStatus.UNUSED.name());
            coupon.setValidStart(validStart);
            coupon.setValidEnd(validEnd);
            memberCouponMapper.insert(coupon);

            return CouponConvert.toMallMemberCouponRsp(coupon, template, now);
        }));
    }

    @Override
    public CursorPageResult<MallMemberCouponRspDTO> myCoupons(
            String shopCode, long customerId, MallMemberCouponQueryReqDTO query) {
        String tab = query.getStatus() == null || query.getStatus().isBlank()
                ? "UNUSED"
                : query.getStatus().trim().toUpperCase();
        if (!ALLOWED_TABS.contains(tab)) {
            throw new BizException(MarketingErrorCode.COUPON_PARAM_INVALID, "状态页签仅支持 UNUSED / USED / EXPIRED");
        }
        ShopRef shop = requireActiveShop(shopCode);
        MemberCouponCursorBO cursor = CursorCodec.decode(query.getCursor(), MemberCouponCursorBO.class);
        LocalDateTime now = LocalDateTime.now(clock);

        return MerchantContext.callAs(shop.merchantId(), () -> {
            List<MemberCoupon> fetched = memberCouponMapper.selectMyCouponsByTab(
                    customerId, tab, now, cursor == null ? null : cursor.getId(), query.getPageSize() + 1);
            if (fetched.isEmpty()) {
                return new CursorPageResult<>(List.of(), null, false);
            }
            Set<Long> templateIds = fetched.stream().map(MemberCoupon::getTemplateId).collect(Collectors.toSet());
            Map<Long, CouponTemplate> templateMap = templateMapper.selectByIdList(templateIds).stream()
                    .collect(Collectors.toMap(CouponTemplate::getId, Function.identity()));
            return CursorPageResult.of(
                    fetched,
                    query.getPageSize(),
                    c -> CursorCodec.encode(new MemberCouponCursorBO(c.getId())),
                    c -> CouponConvert.toMallMemberCouponRsp(c, templateMap.get(c.getTemplateId()), now));
        });
    }

    @Override
    public List<MallFullReductionRspDTO> listActiveFullReductions(String shopCode, Long storeId) {
        ShopRef shop = requireActiveShop(shopCode);
        LocalDateTime now = LocalDateTime.now(clock);
        return MerchantContext.callAs(shop.merchantId(), () -> {
            List<FullReduction> active = fullReductionMapper.selectActiveAt(now);
            if (active.isEmpty()) {
                return List.of();
            }
            if (storeId == null) {
                return active.stream().map(a -> FullReductionConvert.toMallRsp(a, jsonMapper)).toList();
            }
            List<Long> ids = active.stream().map(FullReduction::getId).toList();
            Map<Long, Set<Long>> storeScopeMap = fullReductionScopeMapper.selectByActivityIds(ids).stream()
                    .filter(s -> ScopeTargetType.STORE.name().equals(s.getScopeType()))
                    .collect(Collectors.groupingBy(
                            FullReductionScopeRelation::getActivityId,
                            Collectors.mapping(FullReductionScopeRelation::getTargetId, Collectors.toSet())));
            return active.stream()
                    .filter(a -> ScopeType.ALL.name().equals(a.getStoreScope())
                            || storeScopeMap.getOrDefault(a.getId(), Set.of()).contains(storeId))
                    .map(a -> FullReductionConvert.toMallRsp(a, jsonMapper))
                    .toList();
        });
    }

    private ShopRef requireActiveShop(String shopCode) {
        ShopRef shop = shopDirectory.findByShopCode(shopCode)
                .orElseThrow(() -> new BizException(PlatformErrorCode.SHOP_NOT_FOUND));
        if (!shop.active()) {
            throw new BizException(PlatformErrorCode.MERCHANT_SUSPENDED);
        }
        return shop;
    }
}
