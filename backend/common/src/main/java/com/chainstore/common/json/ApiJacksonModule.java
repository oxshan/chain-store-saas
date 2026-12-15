package com.chainstore.common.json;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.Date;
import java.util.function.BiFunction;
import java.util.function.Function;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.StdSerializer;

/**
 * 接口 JSON 约定（api-conventions 第 5 节）：
 * <ul>
 *   <li>Long / ID 序列化为字符串（见 {@link LongToStringSerializer}）；</li>
 *   <li>时间统一输出为 ISO 8601 带时区偏移；各种时间类型都换算到业务时区后输出。</li>
 * </ul>
 * 日期（{@code LocalDate}）沿用 Jackson 默认的 {@code 2026-12-15}。
 */
public class ApiJacksonModule extends SimpleModule {

    public ApiJacksonModule(ZoneId zone) {
        super("chainstore-api");

        LongToStringSerializer longSerializer = new LongToStringSerializer();
        addSerializer(Long.class, longSerializer);
        addSerializer(Long.TYPE, longSerializer);

        time(Instant.class, zone, i -> i, (i, z) -> i);
        time(OffsetDateTime.class, zone, OffsetDateTime::toInstant, (i, z) -> i.atZone(z).toOffsetDateTime());
        time(ZonedDateTime.class, zone, ZonedDateTime::toInstant, (i, z) -> i.atZone(z));
        time(LocalDateTime.class, zone, l -> l.atZone(zone).toInstant(), (i, z) -> LocalDateTime.ofInstant(i, z));
        time(Date.class, zone, Date::toInstant, (i, z) -> Date.from(i));
    }

    private <T> void time(Class<T> type, ZoneId zone, Function<T, Instant> toInstant, BiFunction<Instant, ZoneId, T> fromInstant) {
        addSerializer(type, new TimeSerializer<>(type, zone, toInstant));
        addDeserializer(type, new TimeDeserializer<>(type, zone, fromInstant));
    }

    private static final class TimeSerializer<T> extends StdSerializer<T> {

        private final ZoneId zone;
        private final Function<T, Instant> toInstant;

        TimeSerializer(Class<T> type, ZoneId zone, Function<T, Instant> toInstant) {
            super(type);
            this.zone = zone;
            this.toInstant = toInstant;
        }

        @Override
        public void serialize(T value, JsonGenerator gen, SerializationContext ctxt) {
            gen.writeString(ApiDateTime.format(toInstant.apply(value), zone));
        }
    }

    private static final class TimeDeserializer<T> extends StdDeserializer<T> {

        private final ZoneId zone;
        private final BiFunction<Instant, ZoneId, T> fromInstant;

        TimeDeserializer(Class<T> type, ZoneId zone, BiFunction<Instant, ZoneId, T> fromInstant) {
            super(type);
            this.zone = zone;
            this.fromInstant = fromInstant;
        }

        @Override
        @SuppressWarnings("unchecked")
        public T deserialize(JsonParser p, DeserializationContext ctxt) {
            if (!p.hasToken(JsonToken.VALUE_STRING)) {
                return (T) ctxt.handleUnexpectedToken(getValueType(ctxt), p);
            }
            String text = p.getString();
            if (text.isBlank()) {
                return null;
            }
            try {
                return fromInstant.apply(ApiDateTime.parse(text, zone), zone);
            } catch (DateTimeParseException e) {
                return (T) ctxt.handleWeirdStringValue(handledType(), text,
                        "时间格式应为 ISO 8601 带时区，例如 2026-12-15T16:30:00+08:00");
            }
        }
    }
}
