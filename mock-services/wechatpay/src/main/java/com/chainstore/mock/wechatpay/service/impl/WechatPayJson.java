package com.chainstore.mock.wechatpay.service.impl;

import com.chainstore.mock.wechatpay.WechatPayApplication;
import com.chainstore.mock.wechatpay.service.ApiException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import tools.jackson.databind.JsonNode;

/** 微信支付接口的时间截断与 JSON 请求字段校验辅助工具。 */
final class WechatPayJson {

    private static final DateTimeFormatter RFC3339 = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private WechatPayJson() {
    }

    /** 当前时间，截到毫秒：数据库列是 DATETIME(3)，带着微秒去比较会出现"刚写进去的时间比现在还晚"。 */
    static LocalDateTime now(Clock clock) {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS);
    }

    static LocalDateTime parseRfc3339(String text, String field) {
        try {
            return OffsetDateTime.parse(text, RFC3339).atZoneSameInstant(WechatPayApplication.ZONE).toLocalDateTime();
        } catch (DateTimeParseException e) {
            throw ApiException.paramError(field + " 不是 RFC 3339 格式");
        }
    }

    static String requiredText(JsonNode node, String field, int maxLength) {
        String value = optionalText(node, field, maxLength);
        if (value == null) {
            throw ApiException.paramError("缺少参数 " + field);
        }
        return value;
    }

    static String optionalText(JsonNode node, String field, int maxLength) {
        JsonNode value = at(node, field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isString()) {
            throw ApiException.paramError(field + " 必须是字符串");
        }
        String text = value.asString();
        if (text.isEmpty()) {
            return null;
        }
        if (text.length() > maxLength) {
            throw ApiException.paramError(field + " 长度不能超过 " + maxLength);
        }
        return text;
    }

    static long requiredAmount(JsonNode node, String field) {
        JsonNode value = at(node, field);
        if (value == null || value.isNull()) {
            throw ApiException.paramError("缺少参数 " + field);
        }
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw ApiException.paramError(field + " 必须是整数（单位：分）");
        }
        long amount = value.asLong();
        if (amount <= 0) {
            throw ApiException.paramError(field + " 必须大于 0");
        }
        return amount;
    }

    /** 按 {@code a.b.c} 逐层取；中间缺了返回 null。 */
    private static JsonNode at(JsonNode node, String path) {
        JsonNode current = node;
        for (String part : path.split("\\.")) {
            if (current == null || !current.isObject()) {
                return null;
            }
            current = current.get(part);
        }
        return current;
    }
}
