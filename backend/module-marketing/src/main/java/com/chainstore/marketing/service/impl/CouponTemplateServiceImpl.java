package com.chainstore.marketing.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.common.error.BizException;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import com.chainstore.marketing.api.MarketingErrorCode;
import com.chainstore.marketing.convert.CouponConvert;
import com.chainstore.marketing.dto.CouponTemplatePageReqDTO;
import com.chainstore.marketing.dto.CouponTemplateRspDTO;
import com.chainstore.marketing.dto.CouponTemplateSaveReqDTO;
import com.chainstore.marketing.enums.ActivityStatus;
import com.chainstore.marketing.enums.CouponType;
import com.chainstore.marketing.enums.ScopeTargetType;
import com.chainstore.marketing.enums.ScopeType;
import com.chainstore.marketing.enums.ValidType;
import com.chainstore.marketing.mapper.CouponScopeRelationMapper;
import com.chainstore.marketing.mapper.CouponTemplateMapper;
import com.chainstore.marketing.model.CouponScopeRelation;
import com.chainstore.marketing.model.CouponTemplate;
import com.chainstore.marketing.service.CouponTemplateService;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CouponTemplateServiceImpl implements CouponTemplateService {

    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "createdAt", "created_at",
            "issuedQty", "issued_qty",
            "totalQty", "total_qty",
            "id", "id");

    private final CouponTemplateMapper templateMapper;
    private final CouponScopeRelationMapper scopeMapper;
    private final ObjectProvider<StoreLocationApi> storeLocationApiProvider;
    private final Clock clock;

    public CouponTemplateServiceImpl(
            CouponTemplateMapper templateMapper,
            CouponScopeRelationMapper scopeMapper,
            ObjectProvider<StoreLocationApi> storeLocationApiProvider,
            Clock clock) {
        this.templateMapper = templateMapper;
        this.scopeMapper = scopeMapper;
        this.storeLocationApiProvider = storeLocationApiProvider;
        this.clock = clock;
    }

    @Override
    public PageResult<CouponTemplateRspDTO> page(CouponTemplatePageReqDTO query) {
        Page<CouponTemplate> page = query.toPage(SORT_COLUMNS, SortOrder.desc("id"));
        String status = query.getStatus() == null ? null : query.getStatus().name();
        String type = query.getType() == null ? null : query.getType().name();
        String keyword = query.getKeyword() == null ? null : query.getKeyword().trim();
        templateMapper.selectTemplatePage(page, status, type, keyword);

        List<CouponTemplate> records = page.getRecords();
        if (records.isEmpty()) {
            return PageResult.of(page, t -> CouponConvert.toRsp(t, List.of()));
        }
        List<Long> ids = records.stream().map(CouponTemplate::getId).toList();
        Map<Long, List<CouponScopeRelation>> scopeMap = scopeMapper.selectByTemplateIds(ids).stream()
                .collect(Collectors.groupingBy(CouponScopeRelation::getTemplateId));
        return PageResult.of(page, t -> CouponConvert.toRsp(t, scopeMap.getOrDefault(t.getId(), List.of())));
    }

    @Override
    public CouponTemplateRspDTO get(long id) {
        CouponTemplate entity = requireTemplate(id);
        List<CouponScopeRelation> scopes = scopeMapper.selectByTemplateId(id);
        return CouponConvert.toRsp(entity, scopes);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CouponTemplateRspDTO create(CouponTemplateSaveReqDTO req) {
        NormalizedScopes scopes = validateAndNormalize(req);

        CouponTemplate entity = new CouponTemplate();
        applyFields(entity, req);
        entity.setIssuedQty(0);
        entity.setStatus(ActivityStatus.ACTIVE.name());
        templateMapper.insert(entity);

        List<CouponScopeRelation> relations = saveScopes(entity.getId(), scopes);
        return CouponConvert.toRsp(entity, relations);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CouponTemplateRspDTO update(long id, CouponTemplateSaveReqDTO req) {
        CouponTemplate existing = templateMapper.selectByIdForUpdate(id);
        if (existing == null) {
            throw new BizException(MarketingErrorCode.COUPON_TEMPLATE_NOT_FOUND);
        }
        NormalizedScopes scopes = validateAndNormalize(req);

        if (req.getTotalQty() < existing.getIssuedQty()) {
            throw new BizException(MarketingErrorCode.COUPON_TOTAL_QTY_TOO_SMALL);
        }

        List<CouponScopeRelation> existingScopes = scopeMapper.selectByTemplateId(id);
        if (existing.getIssuedQty() > 0) {
            verifyRuleUnchanged(existing, existingScopes, req, scopes);
            existing.setName(req.getName().trim());
            existing.setTotalQty(req.getTotalQty());
            existing.setPerCustomerLimit(req.getPerCustomerLimit());
            templateMapper.updateById(existing);
            return CouponConvert.toRsp(existing, existingScopes);
        }

        applyFields(existing, req);
        templateMapper.updateById(existing);
        scopeMapper.deleteByTemplateId(id);
        List<CouponScopeRelation> relations = saveScopes(id, scopes);
        return CouponConvert.toRsp(existing, relations);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CouponTemplateRspDTO stop(long id) {
        CouponTemplate existing = requireTemplate(id);
        if (!ActivityStatus.STOPPED.name().equals(existing.getStatus())) {
            LocalDateTime now = LocalDateTime.now(clock);
            templateMapper.updateStatusToStopped(id, now);
            existing.setStatus(ActivityStatus.STOPPED.name());
            existing.setUpdatedAt(now);
        }
        List<CouponScopeRelation> scopes = scopeMapper.selectByTemplateId(id);
        return CouponConvert.toRsp(existing, scopes);
    }

    private CouponTemplate requireTemplate(long id) {
        CouponTemplate entity = templateMapper.selectById(id);
        if (entity == null) {
            throw new BizException(MarketingErrorCode.COUPON_TEMPLATE_NOT_FOUND);
        }
        return entity;
    }

    private NormalizedScopes validateAndNormalize(CouponTemplateSaveReqDTO req) {
        if (req.getType() == CouponType.AMOUNT_OFF) {
            if (req.getDiscountAmount() == null || req.getDiscountAmount() <= 0) {
                throw new BizException(MarketingErrorCode.COUPON_PARAM_INVALID, "满减券面额必须大于 0");
            }
        } else if (req.getType() == CouponType.DISCOUNT) {
            if (req.getDiscountRate() == null || req.getDiscountRate() < 1 || req.getDiscountRate() > 99) {
                throw new BizException(MarketingErrorCode.COUPON_PARAM_INVALID, "折扣率须在 1 到 99 之间");
            }
            if (req.getMaxDiscountAmount() != null && req.getMaxDiscountAmount() <= 0) {
                throw new BizException(MarketingErrorCode.COUPON_PARAM_INVALID, "封顶金额必须大于 0");
            }
        }

        if (req.getValidType() == ValidType.FIXED) {
            if (req.getValidStart() == null || req.getValidEnd() == null
                    || !req.getValidEnd().isAfter(req.getValidStart())) {
                throw new BizException(MarketingErrorCode.COUPON_PARAM_INVALID, "固定有效期结束时间必须晚于开始时间");
            }
        } else if (req.getValidType() == ValidType.RELATIVE) {
            if (req.getValidDays() == null || req.getValidDays() <= 0) {
                throw new BizException(MarketingErrorCode.COUPON_PARAM_INVALID, "相对有效天数必须大于 0");
            }
        }

        List<Long> storeIds = normalizeScopeIds(req.getStoreScope(), req.getStoreIds());
        List<Long> productIds = normalizeScopeIds(req.getProductScope(), req.getProductIds());

        if (!storeIds.isEmpty()) {
            StoreLocationApi storeApi = storeLocationApiProvider.getIfAvailable();
            if (storeApi != null) {
                List<LocationInfo> found = storeApi.findByIds(storeIds);
                if (found.size() != storeIds.size()) {
                    throw new BizException(MarketingErrorCode.SCOPE_TARGET_NOT_FOUND);
                }
            }
        }
        return new NormalizedScopes(storeIds, productIds);
    }

    private List<Long> normalizeScopeIds(ScopeType scopeType, List<Long> rawIds) {
        if (scopeType == ScopeType.ALL) {
            return List.of();
        }
        if (rawIds == null || rawIds.isEmpty()) {
            throw new BizException(MarketingErrorCode.SCOPE_TARGET_REQUIRED);
        }
        Set<Long> unique = new LinkedHashSet<>();
        for (Long targetId : rawIds) {
            if (targetId == null || targetId <= 0) {
                throw new BizException(MarketingErrorCode.COUPON_PARAM_INVALID, "适用目标 ID 非法");
            }
            unique.add(targetId);
        }
        return new ArrayList<>(unique);
    }

    private void applyFields(CouponTemplate entity, CouponTemplateSaveReqDTO req) {
        entity.setName(req.getName().trim());
        entity.setType(req.getType().name());
        entity.setThresholdAmount(req.getThresholdAmount());
        if (req.getType() == CouponType.AMOUNT_OFF) {
            entity.setDiscountAmount(req.getDiscountAmount());
            entity.setDiscountRate(null);
            entity.setMaxDiscountAmount(null);
        } else {
            entity.setDiscountAmount(null);
            entity.setDiscountRate(req.getDiscountRate());
            entity.setMaxDiscountAmount(req.getMaxDiscountAmount());
        }
        entity.setStoreScope(req.getStoreScope().name());
        entity.setProductScope(req.getProductScope().name());
        entity.setValidType(req.getValidType().name());
        if (req.getValidType() == ValidType.FIXED) {
            entity.setValidStart(req.getValidStart());
            entity.setValidEnd(req.getValidEnd());
            entity.setValidDays(null);
        } else {
            entity.setValidStart(null);
            entity.setValidEnd(null);
            entity.setValidDays(req.getValidDays());
        }
        entity.setTotalQty(req.getTotalQty());
        entity.setPerCustomerLimit(req.getPerCustomerLimit());
    }

    private void verifyRuleUnchanged(
            CouponTemplate existing,
            List<CouponScopeRelation> existingScopes,
            CouponTemplateSaveReqDTO req,
            NormalizedScopes newScopes) {
        boolean sameCore = Objects.equals(existing.getType(), req.getType().name())
                && Objects.equals(existing.getThresholdAmount(), req.getThresholdAmount())
                && Objects.equals(existing.getStoreScope(), req.getStoreScope().name())
                && Objects.equals(existing.getProductScope(), req.getProductScope().name())
                && Objects.equals(existing.getValidType(), req.getValidType().name());
        boolean sameDiscount = req.getType() == CouponType.AMOUNT_OFF
                ? Objects.equals(existing.getDiscountAmount(), req.getDiscountAmount())
                : Objects.equals(existing.getDiscountRate(), req.getDiscountRate())
                        && Objects.equals(existing.getMaxDiscountAmount(), req.getMaxDiscountAmount());
        boolean sameValid = req.getValidType() == ValidType.FIXED
                ? Objects.equals(existing.getValidStart(), req.getValidStart())
                        && Objects.equals(existing.getValidEnd(), req.getValidEnd())
                : Objects.equals(existing.getValidDays(), req.getValidDays());

        Set<Long> existingStoreIds = existingScopes.stream()
                .filter(s -> ScopeTargetType.STORE.name().equals(s.getScopeType()))
                .map(CouponScopeRelation::getTargetId)
                .collect(Collectors.toSet());
        Set<Long> existingProductIds = existingScopes.stream()
                .filter(s -> ScopeTargetType.PRODUCT.name().equals(s.getScopeType()))
                .map(CouponScopeRelation::getTargetId)
                .collect(Collectors.toSet());
        boolean sameScopes = existingStoreIds.equals(Set.copyOf(newScopes.storeIds()))
                && existingProductIds.equals(Set.copyOf(newScopes.productIds()));

        if (!sameCore || !sameDiscount || !sameValid || !sameScopes) {
            throw new BizException(MarketingErrorCode.COUPON_RULE_LOCKED);
        }
    }

    private List<CouponScopeRelation> saveScopes(long templateId, NormalizedScopes scopes) {
        List<CouponScopeRelation> relations = new ArrayList<>();
        for (Long storeId : scopes.storeIds()) {
            CouponScopeRelation rel = new CouponScopeRelation();
            rel.setTemplateId(templateId);
            rel.setScopeType(ScopeTargetType.STORE.name());
            rel.setTargetId(storeId);
            scopeMapper.insert(rel);
            relations.add(rel);
        }
        for (Long productId : scopes.productIds()) {
            CouponScopeRelation rel = new CouponScopeRelation();
            rel.setTemplateId(templateId);
            rel.setScopeType(ScopeTargetType.PRODUCT.name());
            rel.setTargetId(productId);
            scopeMapper.insert(rel);
            relations.add(rel);
        }
        return relations;
    }

    private record NormalizedScopes(List<Long> storeIds, List<Long> productIds) {
    }
}
