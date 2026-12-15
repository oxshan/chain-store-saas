package com.chainstore.fulfillment.internal.logistics;

import com.chainstore.fulfillment.api.TrackNode;
import com.chainstore.fulfillment.api.TrackResult;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/** 把快递 100 的查询结果（实时查询的返回体，或推送里的 lastResult）转成 {@link TrackResult}。 */
final class Kuaidi100ResultParser {

    private static final Logger log = LoggerFactory.getLogger(Kuaidi100ResultParser.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private Kuaidi100ResultParser() {
    }

    /** @return 不是一个带运单号的对象时为 null */
    static TrackResult parse(JsonNode result) {
        if (result == null || !result.isObject()) {
            return null;
        }
        String waybillNo = text(result, "nu");
        if (waybillNo == null) {
            return null;
        }
        List<TrackNode> nodes = new ArrayList<>();
        JsonNode data = result.get("data");
        if (data != null && data.isArray()) {
            for (JsonNode item : data) {
                TrackNode node = node(item);
                if (node != null) {
                    nodes.add(node);
                }
            }
        }
        return new TrackResult(text(result, "com"), waybillNo, text(result, "state"), "1".equals(text(result, "ischeck")), nodes);
    }

    private static TrackNode node(JsonNode item) {
        if (item == null || !item.isObject()) {
            return null;
        }
        // ftime 是格式化后的时间；个别公司只有 time
        LocalDateTime time = time(text(item, "ftime"));
        if (time == null) {
            time = time(text(item, "time"));
        }
        String context = text(item, "context");
        if (time == null || context == null) {
            log.warn("忽略一条无法解析的物流轨迹：缺少时间或内容");
            return null;
        }
        return new TrackNode(time, context, text(item, "statusCode"), text(item, "status"), text(item, "areaName"));
    }

    private static LocalDateTime time(String text) {
        if (text == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(text, TIME);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** 取标量字段的文本（数字、布尔也转成文本）；缺失、null、空串、对象、数组返回 null。 */
    static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.isNull() || value.isContainer()) {
            return null;
        }
        String text = value.asString().trim();
        return text.isEmpty() ? null : text;
    }
}
