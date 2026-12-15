package com.chainstore.marketing.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.common.error.BizException;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import com.chainstore.marketing.api.MarketingErrorCode;
import com.chainstore.marketing.bo.FullReductionTierBO;
import com.chainstore.marketing.convert.FullReductionConvert;
import com.chainstore.marketing.dto.FullReductionPageReqDTO;
import com.chainstore.marketing.dto.FullReductionRspDTO;
import com.chainstore.marketing.dto.FullReductionSaveReqDTO;
import com.chainstore.marketing.dto.FullReductionTierDTO;
import com.chainstore.marketing.enums.ActivityStatus;
import com.chainstore.marketing.enums.ScopeTargetType;
import com.chainstore.marketing.enums.ScopeType;
import com.chainstore.marketing.mapper.FullReductionMapper;
import com.chainstore.marketing.mapper.FullReductionScopeRelationMapper;
import com.chainstore.marketing.model.FullReduction;
import com.chainstore.marketing.model.FullReductionScopeRelation;
import com.chainstore.marketing.service.FullReductionService;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class FullReductionServiceImpl implements FullReductionService {

    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "createdAt", "created_at",
            "startAt", "start_at",
            "endAt", "end_at",
            "id", "id");

    private final FullReductionMapper activityMapper;
    private final FullReductionScopeRelationMapper scopeMapper;
    private final ObjectProvider<StoreLocationApi> storeLocationApiProvider;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public FullReductionServiceImpl(
            FullReductionMapper activityMapper,
            FullReductionScopeRelationMapper scopeMapper,
            ObjectProvider<StoreLocationApi> storeLocationApiProvider,
            JsonMapper jsonMapper,
            Clock clock) {
        this.activityMapper = activityMapper;
        this.scopeMapper = scopeMapper;
        this.storeLocationApiProvider = storeLocationApiProvider;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Override
    public PageResult<FullReductionRspDTO> page(FullReductionPageReqDTO query) {
        Page<FullReduction> page = query.toPage(SORT_COLUMNS, SortOrder.desc("id"));
        String status = query.getStatus() == null ? null : query.getStatus().name();
        String keyword = query.getKeyword() == null ? null : query.getKeyword().trim();
        activityMapper.selectActivityPage(page, status, keyword);

        List<FullReduction> records = page.getRecords();
        if (records.isEmpty()) {
            return PageResult.of(page, a -> FullReductionConvert.toRsp(a, List.of(), jsonMapper));
        }
        List<Long> ids = records.stream().map(FullReduction::getId).toList();
        Map<Long, List<FullReductionScopeRelation>> scopeMap = scopeMapper.selectByActivityIds(ids).stream()
                .collect(Collectors.groupingBy(FullReductionScopeRelation::getActivityId));
        return PageResult.of(page, a -> FullReductionConvert.toRsp(
                a, scopeMap.getOrDefault(a.getId(), List.of()), jsonMapper));
    }

    @Override
    public FullReductionRspDTO get(long id) {
        FullReduction entity = requireActivity(id);
        List<FullReductionScopeRelation> scopes = scopeMapper.selectByActivityId(id);
        return FullReductionConvert.toRsp(entity, scopes, jsonMapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FullReductionRspDTO create(FullReductionSaveReqDTO req) {
        ValidatedInput input = validateAndNormalize(req);
        checkNoConflict(null, req.getStartAt(), req.getEndAt(),
                req.getStoreScope(), Set.copyOf(input.storeIds()),
                req.getProductScope(), Set.copyOf(input.productIds()));

        FullReduction entity = new FullReduction();
        entity.setName(req.getName().trim());
        entity.setTiers(FullReductionConvert.serializeTiers(input.tiers(), jsonMapper));
        entity.setStoreScope(req.getStoreScope().name());
        entity.setProductScope(req.getProductScope().name());
        entity.setStartAt(req.getStartAt());
        entity.setEndAt(req.getEndAt());
        entity.setStatus(ActivityStatus.ACTIVE.name());
        activityMapper.insert(entity);

        List<FullReductionScopeRelation> relations = saveScopes(entity.getId(), input.storeIds(), input.productIds());
        return FullReductionConvert.toRsp(entity, relations, jsonMapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FullReductionRspDTO update(long id, FullReductionSaveReqDTO req) {
        FullReduction existing = requireActivity(id);
        ValidatedInput input = validateAndNormalize(req);

        if (ActivityStatus.ACTIVE.name().equals(existing.getStatus())) {
            checkNoConflict(id, req.getStartAt(), req.getEndAt(),
                    req.getStoreScope(), Set.copyOf(input.storeIds()),
                    req.getProductScope(), Set.copyOf(input.productIds()));
        }

        existing.setName(req.getName().trim());
        existing.setTiers(FullReductionConvert.serializeTiers(input.tiers(), jsonMapper));
        existing.setStoreScope(req.getStoreScope().name());
        existing.setProductScope(req.getProductScope().name());
        existing.setStartAt(req.getStartAt());
        existing.setEndAt(req.getEndAt());
        activityMapper.updateById(existing);

        scopeMapper.deleteByActivityId(id);
        List<FullReductionScopeRelation> relations = saveScopes(id, input.storeIds(), input.productIds());
        return FullReductionConvert.toRsp(existing, relations, jsonMapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FullReductionRspDTO stop(long id) {
        FullReduction existing = requireActivity(id);
        if (!ActivityStatus.STOPPED.name().equals(existing.getStatus())) {
            LocalDateTime now = LocalDateTime.now(clock);
            activityMapper.updateStatusToStopped(id, now);
            existing.setStatus(ActivityStatus.STOPPED.name());
            existing.setUpdatedAt(now);
        }
        List<FullReductionScopeRelation> scopes = scopeMapper.selectByActivityId(id);
        return FullReductionConvert.toRsp(existing, scopes, jsonMapper);
    }

    private FullReduction requireActivity(long id) {
        FullReduction entity = activityMapper.selectById(id);
        if (entity == null) {
            throw new BizException(MarketingErrorCode.FULL_REDUCTION_NOT_FOUND);
        }
        return entity;
    }

    private ValidatedInput validateAndNormalize(FullReductionSaveReqDTO req) {
        if (!req.getEndAt().isAfter(req.getStartAt())) {
            throw new BizException(MarketingErrorCode.FULL_REDUCTION_TIME_INVALID);
        }
        List<FullReductionTierBO> tiers = validateTiers(req.getTiers());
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
        return new ValidatedInput(tiers, storeIds, productIds);
    }

    private List<FullReductionTierBO> validateTiers(List<FullReductionTierDTO> rawTiers) {
        if (rawTiers == null || rawTiers.isEmpty()) {
            throw new BizException(MarketingErrorCode.FULL_REDUCTION_TIER_INVALID, "至少配置一个满减阶梯");
        }
        Set<Long> thresholds = new HashSet<>();
        List<FullReductionTierBO> result = new ArrayList<>(rawTiers.size());
        for (FullReductionTierDTO tier : rawTiers) {
            if (tier.getThresholdAmount() == null || tier.getThresholdAmount() <= 0) {
                throw new BizException(MarketingErrorCode.FULL_REDUCTION_TIER_INVALID, "门槛金额必须大于 0");
            }
            if (tier.getReduceAmount() == null || tier.getReduceAmount() <= 0) {
                throw new BizException(MarketingErrorCode.FULL_REDUCTION_TIER_INVALID, "减免金额必须大于 0");
            }
            if (tier.getReduceAmount() >= tier.getThresholdAmount()) {
                throw new BizException(MarketingErrorCode.FULL_REDUCTION_TIER_INVALID, "减免金额必须小于门槛金额");
            }
            if (!thresholds.add(tier.getThresholdAmount())) {
                throw new BizException(MarketingErrorCode.FULL_REDUCTION_TIER_INVALID, "满减门槛不能重复");
            }
            result.add(new FullReductionTierBO(tier.getThresholdAmount(), tier.getReduceAmount()));
        }
        result.sort(Comparator.comparingLong(FullReductionTierBO::getThreshold));
        return result;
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
                throw new BizException(MarketingErrorCode.FULL_REDUCTION_TIER_INVALID, "适用目标 ID 非法");
            }
            unique.add(targetId);
        }
        return new ArrayList<>(unique);
    }

    private void checkNoConflict(
            Long excludeId,
            LocalDateTime startAt, LocalDateTime endAt,
            ScopeType storeScope, Set<Long> storeIds,
            ScopeType productScope, Set<Long> productIds) {
        List<FullReduction> candidates = activityMapper.selectActiveOverlappingForUpdate(startAt, endAt, excludeId);
        if (candidates.isEmpty()) {
            return;
        }
        List<Long> candidateIds = candidates.stream().map(FullReduction::getId).toList();
        Map<Long, List<FullReductionScopeRelation>> scopeMap = scopeMapper.selectByActivityIds(candidateIds).stream()
                .collect(Collectors.groupingBy(FullReductionScopeRelation::getActivityId));

        for (FullReduction other : candidates) {
            List<FullReductionScopeRelation> otherScopes = scopeMap.getOrDefault(other.getId(), List.of());
            Set<Long> otherStoreIds = otherScopes.stream()
                    .filter(s -> ScopeTargetType.STORE.name().equals(s.getScopeType()))
                    .map(FullReductionScopeRelation::getTargetId)
                    .collect(Collectors.toSet());
            Set<Long> otherProductIds = otherScopes.stream()
                    .filter(s -> ScopeTargetType.PRODUCT.name().equals(s.getScopeType()))
                    .map(FullReductionScopeRelation::getTargetId)
                    .collect(Collectors.toSet());

            boolean conflict = MarketingCalculator.hasFullReductionConflict(
                    startAt, endAt, storeScope, storeIds, productScope, productIds,
                    other.getStartAt(), other.getEndAt(),
                    ScopeType.valueOf(other.getStoreScope()), otherStoreIds,
                    ScopeType.valueOf(other.getProductScope()), otherProductIds);
            if (conflict) {
                throw new BizException(MarketingErrorCode.FULL_REDUCTION_CONFLICT, other.getName());
            }
        }
    }

    private List<FullReductionScopeRelation> saveScopes(long activityId, List<Long> storeIds, List<Long> productIds) {
        List<FullReductionScopeRelation> relations = new ArrayList<>();
        for (Long storeId : storeIds) {
            FullReductionScopeRelation rel = new FullReductionScopeRelation();
            rel.setActivityId(activityId);
            rel.setScopeType(ScopeTargetType.STORE.name());
            rel.setTargetId(storeId);
            scopeMapper.insert(rel);
            relations.add(rel);
        }
        for (Long productId : productIds) {
            FullReductionScopeRelation rel = new FullReductionScopeRelation();
            rel.setActivityId(activityId);
            rel.setScopeType(ScopeTargetType.PRODUCT.name());
            rel.setTargetId(productId);
            scopeMapper.insert(rel);
            relations.add(rel);
        }
        return relations;
    }

    private record ValidatedInput(List<FullReductionTierBO> tiers, List<Long> storeIds, List<Long> productIds) {
    }
}
