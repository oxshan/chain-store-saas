package com.chainstore.product.convert;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** 商品表里 JSON 列（轮播图、可选值、规格）与 Java 对象的转换。 */
public final class ProductJsonConvert {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };
    private static final TypeReference<LinkedHashMap<String, String>> STRING_MAP = new TypeReference<>() {
    };

    private ProductJsonConvert() {
    }

    public static List<String> toStringList(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        List<String> list = MAPPER.readValue(json, STRING_LIST);
        return list == null ? new ArrayList<>() : new ArrayList<>(list);
    }

    public static LinkedHashMap<String, String> toStringMap(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        LinkedHashMap<String, String> map = MAPPER.readValue(json, STRING_MAP);
        return map == null ? new LinkedHashMap<>() : map;
    }

    public static String toJson(List<String> list) {
        return MAPPER.writeValueAsString(list == null ? List.of() : list);
    }

    public static String toJson(Map<String, String> map) {
        return MAPPER.writeValueAsString(map == null ? Map.of() : map);
    }
}
