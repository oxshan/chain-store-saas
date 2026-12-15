package com.chainstore.order.service.impl;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import lombok.Builder;
import lombok.Data;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@Data
final class ItemSnapshot {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .disable(MapperFeature.SORT_CREATOR_PROPERTIES_FIRST)
            .enable(JsonNodeFeature.WRITE_PROPERTIES_SORTED)
            .build();

    private final String title;
    private final String imageKey;
    private final String specText;
    private final String specJson;
    private final String optionsJson;
    private final Long originalPrice;
    private final Long price;
    private final boolean sevenDayReturn;
    private final int presaleLeadMinutes;
    private final String detail;
    private final String md5;

    @Builder
    private ItemSnapshot(String title, String imageKey, String specText, Map<String, String> spec,
                         List<ItemSnapshotOption> options, Long originalPrice, Long price, Boolean sevenDayReturn,
                         Integer presaleLeadMinutes, ObjectNode detail) {
        this.title = Objects.requireNonNull(title);
        this.imageKey = Objects.requireNonNull(imageKey);
        this.specText = Objects.requireNonNull(specText);
        this.specJson = canonicalSpec(spec, specText);
        this.optionsJson = JSON.writeValueAsString(List.copyOf(options));
        this.originalPrice = Objects.requireNonNull(originalPrice);
        this.price = Objects.requireNonNull(price);
        this.sevenDayReturn = sevenDayReturn;
        this.presaleLeadMinutes = presaleLeadMinutes;
        this.detail = JSON.writeValueAsString(Objects.requireNonNull(detail));
        this.md5 = contentMd5();
    }

    private static String canonicalSpec(Map<String, String> spec, String specText) {
        if (spec == null || spec.isEmpty() != specText.isEmpty()) {
            throw new IllegalArgumentException("须提供服务端规格，仅无规格维度时可传空映射和空展示文字");
        }
        spec.forEach((name, value) -> {
            if (name == null || name.isBlank() || value == null || value.isBlank()) {
                throw new IllegalArgumentException("规格名称和值不能为空");
            }
        });
        return JSON.writeValueAsString(new TreeMap<>(spec));
    }

    private String contentMd5() {
        byte[] content = JSON.writeValueAsBytes(List.of(title, imageKey, specText, specJson, optionsJson,
                originalPrice, price, sevenDayReturn, presaleLeadMinutes, detail));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
