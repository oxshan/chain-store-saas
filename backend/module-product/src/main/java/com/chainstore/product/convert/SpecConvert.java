package com.chainstore.product.convert;

import com.chainstore.product.dto.MallSpecGroupRspDTO;
import com.chainstore.product.enums.SkuStatus;
import com.chainstore.product.model.Sku;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * SKU 规格的转换。
 *
 * <p>MySQL 的 JSON 类型不保留对象的键顺序，规格项顺序（如先「尺寸」后「口味」）从保存时生成的 {@code spec_text}
 * 恢复：{@code spec_text} 是按规格项顺序拼接的值。
 */
public final class SpecConvert {

    /** 规格值之间的分隔符 */
    public static final String SEPARATOR = " / ";

    private SpecConvert() {
    }

    /** 展示文字：按顺序拼接规格值；单规格为空串。 */
    public static String text(Map<String, String> spec) {
        return spec == null ? "" : String.join(SEPARATOR, spec.values());
    }

    /** 按保存时的顺序还原规格。 */
    public static LinkedHashMap<String, String> ordered(String specJson, String specText) {
        LinkedHashMap<String, String> raw = ProductJsonConvert.toStringMap(specJson);
        if (raw.size() < 2 || specText == null || specText.isEmpty()) {
            return raw;
        }
        LinkedHashMap<String, String> ordered = new LinkedHashMap<>();
        for (String value : specText.split(SEPARATOR, -1)) {
            Iterator<Map.Entry<String, String>> it = raw.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, String> entry = it.next();
                if (entry.getValue().equals(value)) {
                    ordered.put(entry.getKey(), entry.getValue());
                    it.remove();
                    break;
                }
            }
        }
        ordered.putAll(raw);
        return ordered;
    }

    public static LinkedHashMap<String, String> ordered(Sku sku) {
        return ordered(sku.getSpecJson(), sku.getSpecText());
    }

    /** 规格选择器：从 SKU（含停用的）汇总各规格项的可选值，按 SKU 设置顺序。单规格商品为空列表。 */
    public static List<MallSpecGroupRspDTO> groups(List<Sku> skus) {
        Map<String, Set<String>> groups = new LinkedHashMap<>();
        for (Sku sku : skus) {
            ordered(sku).forEach((k, v) -> groups.computeIfAbsent(k, x -> new LinkedHashSet<>()).add(v));
        }
        List<MallSpecGroupRspDTO> result = new ArrayList<>();
        groups.forEach((name, values) -> {
            MallSpecGroupRspDTO group = new MallSpecGroupRspDTO();
            group.setName(name);
            group.setValues(new ArrayList<>(values));
            result.add(group);
        });
        return result;
    }

    /** 规格摘要（后台列表），如「尺寸 3 · 口味 2」：只统计启用的 SKU；单规格为空串。 */
    public static String summary(List<Sku> skus) {
        List<Sku> active = skus.stream().filter(s -> s.getStatus() == SkuStatus.ACTIVE).toList();
        List<String> parts = new ArrayList<>();
        for (MallSpecGroupRspDTO group : groups(active)) {
            parts.add(group.getName() + " " + group.getValues().size());
        }
        return String.join(" · ", parts);
    }
}
