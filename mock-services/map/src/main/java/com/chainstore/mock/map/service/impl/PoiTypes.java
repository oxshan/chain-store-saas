package com.chainstore.mock.map.service.impl;

import com.chainstore.mock.map.model.TestPoi;
import java.util.Arrays;
import java.util.List;

/** POI 分类过滤（逆地理编码的 poitype、输入提示的 type）。 */
final class PoiTypes {

    private PoiTypes() {
    }

    /** 拆分 "|" 分隔的分类；为空返回空列表（不过滤）。 */
    static List<String> parse(String types) {
        if (types == null || types.isBlank()) {
            return List.of();
        }
        return Arrays.stream(types.split("\\|")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    /** 没有给分类时都匹配；分类码按层级前缀匹配（060000 匹配 06xxxx，060100 匹配 0601xx），否则按类型名称包含。 */
    static boolean matches(TestPoi poi, List<String> types) {
        return types.isEmpty() || types.stream().anyMatch(t -> matches(poi, t));
    }

    private static boolean matches(TestPoi poi, String type) {
        if (type.matches("\\d{6}")) {
            return poi.getTypecode().startsWith(type.replaceAll("(00)+$", ""));
        }
        return poi.getType().contains(type);
    }
}
