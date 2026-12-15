package com.chainstore.fulfillment.internal.freight;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.common.error.BizException;
import com.chainstore.common.region.Region;
import com.chainstore.common.region.RegionService;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import com.chainstore.fulfillment.api.FreightApi;
import com.chainstore.fulfillment.api.FreightTemplateUsageChecker;
import com.chainstore.fulfillment.api.FulfillmentErrorCode;
import com.chainstore.fulfillment.internal.freight.FreightCalculator.GroupResult;
import com.chainstore.fulfillment.internal.freight.FreightCalculator.Rule;
import com.chainstore.fulfillment.internal.freight.FreightCalculator.Template;
import com.chainstore.fulfillment.internal.freight.FreightDtos.ListQuery;
import com.chainstore.fulfillment.internal.freight.FreightDtos.PreviewRequest;
import com.chainstore.fulfillment.internal.freight.FreightDtos.PreviewView;
import com.chainstore.fulfillment.internal.freight.FreightDtos.RuleRequest;
import com.chainstore.fulfillment.internal.freight.FreightDtos.RuleView;
import com.chainstore.fulfillment.internal.freight.FreightDtos.TemplateRequest;
import com.chainstore.fulfillment.internal.freight.FreightDtos.TemplateSummary;
import com.chainstore.fulfillment.internal.freight.FreightDtos.TemplateView;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * 运费模板的管理与计算。所有读写都在当前商户上下文里，多租户插件自动加商户条件；别的商户的模板一律是"不存在"。
 */
@Service
public class FreightTemplateService implements FreightApi {

    /** 排序白名单；默认按更新时间倒序，再按 ID 倒序保证稳定。 */
    private static final Map<String, String> SORT_COLUMNS = Map.of("updatedAt", "updated_at", "id", "id");
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private final FreightTemplateMapper templates;
    private final FreightRuleMapper rules;
    private final RegionService regions;
    private final JsonMapper json;
    private final ObjectProvider<FreightTemplateUsageChecker> usageCheckers;

    public FreightTemplateService(FreightTemplateMapper templates, FreightRuleMapper rules, RegionService regions,
            JsonMapper json, ObjectProvider<FreightTemplateUsageChecker> usageCheckers) {
        this.templates = templates;
        this.rules = rules;
        this.regions = regions;
        this.json = json;
        this.usageCheckers = usageCheckers;
    }

    // ---------- 管理 ----------

    public PageResult<TemplateSummary> page(ListQuery query) {
        Page<FreightTemplate> page = query.toPage(SORT_COLUMNS, SortOrder.desc("updatedAt"), SortOrder.desc("id"));
        Page<FreightTemplate> result = templates.selectPage(page, Wrappers.lambdaQuery());
        Map<Long, List<FreightRule>> rulesByTemplate = rulesOf(result.getRecords().stream().map(FreightTemplate::getId).toList());
        return PageResult.of(result, t -> summary(t, rulesByTemplate.getOrDefault(t.getId(), List.of())));
    }

    public TemplateView get(long id) {
        FreightTemplate template = require(id);
        return view(template, rulesOf(List.of(id)).getOrDefault(id, List.of()));
    }

    @Transactional
    public TemplateView create(TemplateRequest request) {
        List<FreightRule> normalized = normalizeRules(request.rules());
        FreightTemplate template = new FreightTemplate();
        template.setName(request.name().trim());
        template.setChargeType(request.chargeType());
        template.setFreeThresholdAmount(request.freeThresholdAmount());
        templates.insert(template);
        insertRules(template.getId(), normalized);
        return get(template.getId());
    }

    /** 整体更新：模板字段覆盖，规则全部替换。先更新模板行（行锁），同一模板的并发修改串行执行。 */
    @Transactional
    public TemplateView update(long id, TemplateRequest request) {
        List<FreightRule> normalized = normalizeRules(request.rules());
        int updated = templates.update(new FreightTemplate(), Wrappers.<FreightTemplate>lambdaUpdate()
                .eq(FreightTemplate::getId, id)
                .set(FreightTemplate::getName, request.name().trim())
                .set(FreightTemplate::getChargeType, request.chargeType())
                .set(FreightTemplate::getFreeThresholdAmount, request.freeThresholdAmount()));
        if (updated == 0) {
            throw new BizException(FulfillmentErrorCode.FREIGHT_TEMPLATE_NOT_FOUND);
        }
        rules.delete(Wrappers.<FreightRule>lambdaQuery().eq(FreightRule::getTemplateId, id));
        insertRules(id, normalized);
        return get(id);
    }

    /** 被引用（例如商品绑定了它）时不能删除；引用检查由其他模块实现 {@link FreightTemplateUsageChecker}。 */
    @Transactional
    public void delete(long id) {
        require(id);
        long usages = usageCheckers.orderedStream().mapToLong(checker -> checker.countUsages(id)).sum();
        if (usages > 0) {
            throw new BizException(FulfillmentErrorCode.FREIGHT_TEMPLATE_IN_USE, usages);
        }
        if (templates.deleteById(id) == 0) {
            throw new BizException(FulfillmentErrorCode.FREIGHT_TEMPLATE_NOT_FOUND);
        }
        rules.delete(Wrappers.<FreightRule>lambdaQuery().eq(FreightRule::getTemplateId, id));
    }

    // ---------- 计算 ----------

    @Override
    public FreightQuote calculate(FreightRequest request) {
        String province = requireProvince(request.provinceCode()).code();
        Set<Long> ids = request.lines().stream().map(FreightLine::templateId).collect(Collectors.toSet());
        Map<Long, Template> loaded = loadTemplates(ids);
        if (loaded.size() != ids.size()) {
            throw new BizException(FulfillmentErrorCode.FREIGHT_TEMPLATE_NOT_FOUND);
        }
        return FreightCalculator.quote(province, request.lines(), loaded);
    }

    /** 后台编辑时试算：可以用已保存的模板，也可以用编辑中未保存的内容。 */
    public PreviewView preview(PreviewRequest request) {
        if ((request.templateId() == null) == (request.template() == null)) {
            throw new BizException(FulfillmentErrorCode.FREIGHT_PREVIEW_TEMPLATE_REQUIRED);
        }
        Region province = requireProvince(request.provinceCode());
        Template template;
        if (request.templateId() != null) {
            template = loadTemplates(Set.of(request.templateId())).get(request.templateId());
            if (template == null) {
                throw new BizException(FulfillmentErrorCode.FREIGHT_TEMPLATE_NOT_FOUND);
            }
        } else {
            TemplateRequest draft = request.template();
            template = new Template(0, draft.chargeType(), draft.freeThresholdAmount(),
                    normalizeRules(draft.rules()).stream().map(this::toRule).toList());
        }
        GroupResult result = FreightCalculator.group(template, province.code(), request.quantity(),
                request.weightGrams() == null ? 0 : request.weightGrams(),
                request.goodsAmount() == null ? 0 : request.goodsAmount());
        String matched = !result.deliverable() ? null : result.matched().isDefault() ? "DEFAULT" : "REGION";
        return new PreviewView(result.deliverable(), result.freeShipping(), result.freightAmount(), matched, province.name());
    }

    // ---------- 内部 ----------

    private FreightTemplate require(long id) {
        FreightTemplate template = templates.selectById(id);
        if (template == null) {
            // 别的商户的模板在这里同样是"不存在"
            throw new BizException(FulfillmentErrorCode.FREIGHT_TEMPLATE_NOT_FOUND);
        }
        return template;
    }

    private Region requireProvince(String code) {
        return regions.find(code == null ? null : code.trim())
                .filter(r -> r.level() == Region.LEVEL_PROVINCE)
                .orElseThrow(() -> new BizException(FulfillmentErrorCode.DELIVERY_REGION_INVALID));
    }

    private Map<Long, Template> loadTemplates(Collection<Long> ids) {
        List<FreightTemplate> found = templates.selectByIds(ids);
        if (found.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<FreightRule>> byTemplate = rulesOf(found.stream().map(FreightTemplate::getId).toList());
        Map<Long, Template> result = new HashMap<>();
        for (FreightTemplate t : found) {
            result.put(t.getId(), new Template(t.getId(), t.getChargeType(), t.getFreeThresholdAmount(),
                    byTemplate.getOrDefault(t.getId(), List.of()).stream().map(this::toRule).toList()));
        }
        return result;
    }

    private Map<Long, List<FreightRule>> rulesOf(List<Long> templateIds) {
        if (templateIds.isEmpty()) {
            return Map.of();
        }
        return rules.selectList(Wrappers.<FreightRule>lambdaQuery()
                        .in(FreightRule::getTemplateId, templateIds)
                        .orderByAsc(FreightRule::getId))
                .stream().collect(Collectors.groupingBy(FreightRule::getTemplateId));
    }

    private void insertRules(long templateId, List<FreightRule> normalized) {
        for (FreightRule rule : normalized) {
            rule.setTemplateId(templateId);
            rules.insert(rule);
        }
    }

    /**
     * 校验并规整规则：有且只有一条默认规则（地区为空）；指定地区的规则至少一个省、只能是省级编码、同一省不能出现在两条规则里；
     * 可配送规则的首件 / 续件 ≥ 1、费用必填；不配送规则的单位和费用存 0。
     * 返回顺序：默认规则、可配送的指定地区、不配送地区。
     */
    List<FreightRule> normalizeRules(List<RuleRequest> requests) {
        long defaults = requests.stream().filter(r -> Boolean.TRUE.equals(r.isDefault())).count();
        if (defaults != 1) {
            throw new BizException(FulfillmentErrorCode.FREIGHT_DEFAULT_RULE_REQUIRED);
        }
        Set<String> seen = new HashSet<>();
        List<FreightRule> result = new ArrayList<>(requests.size());
        for (RuleRequest request : requests) {
            boolean isDefault = request.isDefault();
            boolean deliverable = request.deliverable();
            List<String> codes = new ArrayList<>(new LinkedHashSet<>(
                    request.regionCodes() == null ? List.of() : request.regionCodes().stream().map(String::trim).toList()));
            if (isDefault) {
                codes = List.of();
            } else if (codes.isEmpty()) {
                throw new BizException(FulfillmentErrorCode.FREIGHT_RULE_REGION_REQUIRED);
            }
            for (String code : codes) {
                Region province = regions.find(code).filter(r -> r.level() == Region.LEVEL_PROVINCE)
                        .orElseThrow(() -> new BizException(FulfillmentErrorCode.FREIGHT_REGION_INVALID, code));
                if (!seen.add(code)) {
                    throw new BizException(FulfillmentErrorCode.FREIGHT_REGION_DUPLICATED, province.name());
                }
            }
            FreightRule rule = new FreightRule();
            rule.setRegionCodes(json.writeValueAsString(codes.stream().sorted().toList()));
            rule.setIsDefault(isDefault);
            rule.setDeliverable(deliverable);
            if (deliverable) {
                if (request.firstUnit() == null || request.firstUnit() < 1
                        || request.additionalUnit() == null || request.additionalUnit() < 1
                        || request.firstFeeAmount() == null || request.additionalFeeAmount() == null) {
                    throw new BizException(FulfillmentErrorCode.FREIGHT_RULE_UNIT_INVALID);
                }
                rule.setFirstUnit(request.firstUnit());
                rule.setFirstFee(request.firstFeeAmount());
                rule.setAdditionalUnit(request.additionalUnit());
                rule.setAdditionalFee(request.additionalFeeAmount());
            } else {
                rule.setFirstUnit(0);
                rule.setFirstFee(0L);
                rule.setAdditionalUnit(0);
                rule.setAdditionalFee(0L);
            }
            result.add(rule);
        }
        result.sort(RULE_ORDER);
        return result;
    }

    /** 默认规则、可配送的指定地区、不配送地区；同类保持原顺序（sort 是稳定的）。 */
    private static final Comparator<FreightRule> RULE_ORDER = Comparator.comparingInt(
            r -> Boolean.TRUE.equals(r.getIsDefault()) ? 0 : Boolean.TRUE.equals(r.getDeliverable()) ? 1 : 2);

    private List<String> codes(FreightRule rule) {
        return json.readValue(rule.getRegionCodes(), STRING_LIST);
    }

    private Rule toRule(FreightRule rule) {
        return new Rule(Set.copyOf(codes(rule)), Boolean.TRUE.equals(rule.getIsDefault()), rule.getFirstUnit(),
                rule.getFirstFee(), rule.getAdditionalUnit(), rule.getAdditionalFee(), Boolean.TRUE.equals(rule.getDeliverable()));
    }

    private TemplateView view(FreightTemplate template, List<FreightRule> templateRules) {
        List<RuleView> views = templateRules.stream().sorted(RULE_ORDER).map(rule -> {
            List<String> codes = codes(rule);
            List<String> names = codes.stream().map(c -> regions.find(c).map(Region::name).orElse(c)).toList();
            return new RuleView(codes, names, Boolean.TRUE.equals(rule.getIsDefault()), rule.getFirstUnit(), rule.getFirstFee(),
                    rule.getAdditionalUnit(), rule.getAdditionalFee(), Boolean.TRUE.equals(rule.getDeliverable()));
        }).toList();
        return new TemplateView(template.getId(), template.getName(), template.getChargeType(), template.getFreeThresholdAmount(),
                views, template.getCreatedAt(), template.getUpdatedAt());
    }

    private TemplateSummary summary(FreightTemplate template, List<FreightRule> templateRules) {
        int regionRules = 0;
        int undeliverable = 0;
        for (FreightRule rule : templateRules) {
            if (Boolean.TRUE.equals(rule.getIsDefault())) {
                continue;
            }
            if (Boolean.TRUE.equals(rule.getDeliverable())) {
                regionRules++;
            } else {
                undeliverable += codes(rule).size();
            }
        }
        return new TemplateSummary(template.getId(), template.getName(), template.getChargeType(),
                template.getFreeThresholdAmount(), regionRules, undeliverable, template.getUpdatedAt());
    }
}
