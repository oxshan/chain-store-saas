package com.chainstore.common.json;

import com.fasterxml.jackson.annotation.JsonFormat;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.ser.std.StdSerializer;

/**
 * {@code Long / long} 默认序列化为字符串，避免雪花 ID 在 JS 里超过 2^53 丢精度。
 *
 * <p>两种情况按数字输出：
 * <ul>
 *   <li>金额字段：字段名以 {@code Amount} / {@code Price} 结尾（或就叫 amount / price），单位分，约定为整数；</li>
 *   <li>显式标注 {@code @JsonFormat(shape = JsonFormat.Shape.NUMBER)} 的字段，例如分页的 total、各种数量。</li>
 * </ul>
 * 默认转字符串而不是反过来按字段名识别 ID，是因为漏标时只是类型不符，不会悄悄丢精度。
 */
public class LongToStringSerializer extends StdSerializer<Long> {

    private final boolean asNumber;

    public LongToStringSerializer() {
        this(false);
    }

    private LongToStringSerializer(boolean asNumber) {
        super(Long.class);
        this.asNumber = asNumber;
    }

    @Override
    public ValueSerializer<?> createContextual(SerializationContext ctxt, BeanProperty property) {
        boolean number = property != null && (isMoneyName(property.getName()) || hasNumberShape(ctxt, property));
        return number == asNumber ? this : new LongToStringSerializer(number);
    }

    @Override
    public void serialize(Long value, JsonGenerator gen, SerializationContext ctxt) {
        if (asNumber) {
            gen.writeNumber(value);
        } else {
            gen.writeString(Long.toString(value));
        }
    }

    static boolean isMoneyName(String name) {
        if (name == null) {
            return false;
        }
        return name.equals("amount") || name.equals("price") || name.endsWith("Amount") || name.endsWith("Price");
    }

    private static boolean hasNumberShape(SerializationContext ctxt, BeanProperty property) {
        JsonFormat.Value format = property.findPropertyFormat(ctxt.getConfig(), Long.class);
        return format != null && format.getShape().isNumeric();
    }
}
