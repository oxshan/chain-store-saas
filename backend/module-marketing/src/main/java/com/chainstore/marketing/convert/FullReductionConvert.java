package com.chainstore.marketing.convert;

import com.chainstore.marketing.bo.FullReductionTierBO;
import com.chainstore.marketing.dto.FullReductionRspDTO;
import com.chainstore.marketing.dto.FullReductionTierDTO;
import com.chainstore.marketing.dto.MallFullReductionRspDTO;
import com.chainstore.marketing.enums.ScopeTargetType;
import com.chainstore.marketing.model.FullReduction;
import com.chainstore.marketing.model.FullReductionScopeRelation;
import java.util.List;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** 满减活动模型与 DTO 转换。 */
public final class FullReductionConvert {

    private static final TypeReference<List<FullReductionTierBO>> TIER_LIST_TYPE = new TypeReference<>() {
    };

    private FullReductionConvert() {
    }

    public static List<FullReductionTierBO> parseTiers(String tiersJson, JsonMapper jsonMapper) {
        if (tiersJson == null || tiersJson.isBlank()) {
            return List.of();
        }
        return jsonMapper.readValue(tiersJson, TIER_LIST_TYPE);
    }

    public static String serializeTiers(List<FullReductionTierBO> tiers, JsonMapper jsonMapper) {
        return jsonMapper.writeValueAsString(tiers);
    }

    public static List<FullReductionTierDTO> toTierDtos(List<FullReductionTierBO> tiers) {
        return tiers.stream()
                .map(t -> FullReductionTierDTO.builder()
                        .thresholdAmount(t.getThreshold())
                        .reduceAmount(t.getReduce())
                        .build())
                .toList();
    }

    public static FullReductionRspDTO toRsp(
            FullReduction entity, List<FullReductionScopeRelation> scopes, JsonMapper jsonMapper) {
        List<Long> storeIds = scopes == null ? List.of() : scopes.stream()
                .filter(s -> ScopeTargetType.STORE.name().equals(s.getScopeType()))
                .map(FullReductionScopeRelation::getTargetId)
                .toList();
        List<Long> productIds = scopes == null ? List.of() : scopes.stream()
                .filter(s -> ScopeTargetType.PRODUCT.name().equals(s.getScopeType()))
                .map(FullReductionScopeRelation::getTargetId)
                .toList();
        return FullReductionRspDTO.builder()
                .id(entity.getId())
                .name(entity.getName())
                .tiers(toTierDtos(parseTiers(entity.getTiers(), jsonMapper)))
                .storeScope(entity.getStoreScope())
                .storeIds(storeIds)
                .productScope(entity.getProductScope())
                .productIds(productIds)
                .startAt(entity.getStartAt())
                .endAt(entity.getEndAt())
                .status(entity.getStatus())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public static MallFullReductionRspDTO toMallRsp(FullReduction entity, JsonMapper jsonMapper) {
        return MallFullReductionRspDTO.builder()
                .id(entity.getId())
                .name(entity.getName())
                .tiers(toTierDtos(parseTiers(entity.getTiers(), jsonMapper)))
                .storeScope(entity.getStoreScope())
                .productScope(entity.getProductScope())
                .startAt(entity.getStartAt())
                .endAt(entity.getEndAt())
                .build();
    }
}
