package com.chainstore.fulfillment.convert;

import com.chainstore.fulfillment.dto.FreightPreviewRspDTO;
import com.chainstore.fulfillment.dto.FreightRuleRspDTO;
import com.chainstore.fulfillment.dto.FreightTemplateRspDTO;
import com.chainstore.fulfillment.dto.FreightTemplateSummaryRspDTO;
import com.chainstore.fulfillment.model.FreightRule;
import com.chainstore.fulfillment.model.FreightTemplate;
import java.util.List;

/** 运费模板与规则实体到响应 DTO 的转换器。 */
public final class FreightConvert {

    private FreightConvert() {
    }

    public static FreightRuleRspDTO toRuleRsp(
            FreightRule rule, List<String> regionCodes, List<String> regionNames) {
        if (rule == null) {
            return null;
        }
        return FreightRuleRspDTO.builder()
                .regionCodes(regionCodes)
                .regionNames(regionNames)
                .isDefault(Boolean.TRUE.equals(rule.getIsDefault()))
                .firstUnit(rule.getFirstUnit())
                .firstFeeAmount(rule.getFirstFee())
                .additionalUnit(rule.getAdditionalUnit())
                .additionalFeeAmount(rule.getAdditionalFee())
                .deliverable(Boolean.TRUE.equals(rule.getDeliverable()))
                .build();
    }

    public static FreightTemplateRspDTO toTemplateRsp(
            FreightTemplate template, List<FreightRuleRspDTO> rules) {
        if (template == null) {
            return null;
        }
        return FreightTemplateRspDTO.builder()
                .id(template.getId())
                .name(template.getName())
                .chargeType(template.getChargeType())
                .freeThresholdAmount(template.getFreeThresholdAmount())
                .rules(rules)
                .createdAt(template.getCreatedAt())
                .updatedAt(template.getUpdatedAt())
                .build();
    }

    public static FreightTemplateSummaryRspDTO toTemplateSummaryRsp(
            FreightTemplate template, int regionRuleCount, int undeliverableProvinceCount) {
        if (template == null) {
            return null;
        }
        return FreightTemplateSummaryRspDTO.builder()
                .id(template.getId())
                .name(template.getName())
                .chargeType(template.getChargeType())
                .freeThresholdAmount(template.getFreeThresholdAmount())
                .regionRuleCount(regionRuleCount)
                .undeliverableProvinceCount(undeliverableProvinceCount)
                .updatedAt(template.getUpdatedAt())
                .build();
    }

    public static FreightPreviewRspDTO toPreviewRsp(
            boolean deliverable,
            boolean freeShipping,
            long freightAmount,
            String matchedRule,
            String provinceName) {
        return FreightPreviewRspDTO.builder()
                .deliverable(deliverable)
                .freeShipping(freeShipping)
                .freightAmount(freightAmount)
                .matchedRule(matchedRule)
                .provinceName(provinceName)
                .build();
    }
}
