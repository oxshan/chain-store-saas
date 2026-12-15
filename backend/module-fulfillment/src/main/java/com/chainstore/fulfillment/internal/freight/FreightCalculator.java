package com.chainstore.fulfillment.internal.freight;

import com.chainstore.fulfillment.api.FreightApi.FreightGroupQuote;
import com.chainstore.fulfillment.api.FreightApi.FreightLine;
import com.chainstore.fulfillment.api.FreightApi.FreightQuote;
import com.chainstore.fulfillment.api.FreightChargeType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 运费计算的纯逻辑（不访问数据库），规则见 {@link com.chainstore.fulfillment.api.FreightApi}。金额都是分，只用整数运算；
 * 溢出时抛 {@link ArithmeticException}，不会悄悄算错。
 */
final class FreightCalculator {

    private FreightCalculator() {
    }

    /** 计算用的模板。 */
    record Template(long id, FreightChargeType chargeType, long freeThresholdAmount, List<Rule> rules) {

        Template {
            rules = List.copyOf(rules);
        }

        /** 命中具体省的规则优先，否则用默认规则；都没有时为 null（校验保证不会发生）。 */
        Rule match(String provinceCode) {
            Rule fallback = null;
            for (Rule rule : rules) {
                if (rule.isDefault()) {
                    fallback = rule;
                } else if (rule.regionCodes().contains(provinceCode)) {
                    return rule;
                }
            }
            return fallback;
        }
    }

    /** 计算用的规则；单位：按件为件，按重量为克。 */
    record Rule(Set<String> regionCodes, boolean isDefault, int firstUnit, long firstFee, int additionalUnit,
            long additionalFee, boolean deliverable) {

        Rule {
            regionCodes = Set.copyOf(regionCodes);
        }

        /** 首件（首重）内收首费；超出部分每个续件（续重）收一次续费，不足一个按一个算。 */
        long fee(long units) {
            long extra = units - firstUnit;
            if (extra <= 0) {
                return firstFee;
            }
            long steps = Math.ceilDiv(extra, (long) additionalUnit);
            return Math.addExact(firstFee, Math.multiplyExact(steps, additionalFee));
        }
    }

    /**
     * 一组商品（同一模板）的运费。
     *
     * @param matched      命中的规则；没有命中时为 null，按不可配送处理
     * @param deliverable  是否可配送
     * @param freeShipping 是否满额包邮
     */
    record GroupResult(Rule matched, boolean deliverable, boolean freeShipping, long freightAmount) {
    }

    /**
     * 按组内合计计算一组的运费。
     *
     * @param quantity    组内件数合计
     * @param weightGrams 组内重量合计（克）
     * @param goodsAmount 组内商品金额合计（分）
     */
    static GroupResult group(Template template, String provinceCode, long quantity, long weightGrams, long goodsAmount) {
        Rule rule = template.match(provinceCode);
        if (rule == null || !rule.deliverable()) {
            return new GroupResult(rule, false, false, 0);
        }
        if (template.freeThresholdAmount() > 0 && goodsAmount >= template.freeThresholdAmount()) {
            return new GroupResult(rule, true, true, 0);
        }
        long units = template.chargeType() == FreightChargeType.BY_WEIGHT ? weightGrams : quantity;
        return new GroupResult(rule, true, false, rule.fee(units));
    }

    /** 多行商品：按模板分组，各组运费相加。{@code templates} 必须包含所有行用到的模板。 */
    static FreightQuote quote(String provinceCode, List<FreightLine> lines, Map<Long, Template> templates) {
        Map<Long, List<Integer>> groups = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            groups.computeIfAbsent(lines.get(i).templateId(), k -> new ArrayList<>()).add(i);
        }
        long total = 0;
        List<Integer> undeliverable = new ArrayList<>();
        List<FreightGroupQuote> quotes = new ArrayList<>(groups.size());
        for (Map.Entry<Long, List<Integer>> entry : groups.entrySet()) {
            Template template = templates.get(entry.getKey());
            if (template == null) {
                throw new IllegalArgumentException("缺少运费模板 " + entry.getKey());
            }
            long quantity = 0;
            long weight = 0;
            long amount = 0;
            for (int index : entry.getValue()) {
                FreightLine line = lines.get(index);
                quantity = Math.addExact(quantity, line.quantity());
                weight = Math.addExact(weight, Math.multiplyExact(line.weightGrams(), (long) line.quantity()));
                amount = Math.addExact(amount, line.lineAmount());
            }
            GroupResult result = group(template, provinceCode, quantity, weight, amount);
            if (!result.deliverable()) {
                undeliverable.addAll(entry.getValue());
            }
            total = Math.addExact(total, result.freightAmount());
            quotes.add(new FreightGroupQuote(template.id(), entry.getValue(), result.deliverable(), result.freeShipping(),
                    result.freightAmount()));
        }
        undeliverable.sort(null);
        return new FreightQuote(total, undeliverable.isEmpty(), undeliverable, quotes);
    }
}
