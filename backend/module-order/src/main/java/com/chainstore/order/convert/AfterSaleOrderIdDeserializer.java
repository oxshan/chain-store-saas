package com.chainstore.order.convert;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;

/** 接受十进制字符串和整数，避免浮点 ID 被截断到另一笔订单。 */
public final class AfterSaleOrderIdDeserializer extends StdDeserializer<Long> {

    public AfterSaleOrderIdDeserializer() {
        super(Long.class);
    }

    @Override
    public Long deserialize(JsonParser parser, DeserializationContext context) {
        if (parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
            return parser.getLongValue();
        }
        if (!parser.hasToken(JsonToken.VALUE_STRING)) {
            return (Long) context.handleUnexpectedToken(getValueType(context), parser);
        }
        String id = parser.getString();
        if (id.matches("[0-9]{1,19}")) {
            try {
                return Long.valueOf(id);
            } catch (NumberFormatException overflow) {
                return (Long) context.handleWeirdStringValue(Long.class, id, "订单 ID 超出范围");
            }
        }
        return (Long) context.handleWeirdStringValue(Long.class, id, "订单 ID 必须为正整数");
    }
}
