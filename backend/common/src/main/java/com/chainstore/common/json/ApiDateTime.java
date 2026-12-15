package com.chainstore.common.json;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/** 接口里时间的统一格式：ISO 8601 带时区偏移，精确到秒，例如 {@code 2026-12-15T16:30:00+08:00}。 */
public final class ApiDateTime {

    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx");

    private ApiDateTime() {
    }

    public static String format(Instant instant, ZoneId zone) {
        return FORMAT.format(instant.truncatedTo(ChronoUnit.SECONDS).atZone(zone).toOffsetDateTime());
    }

    public static String format(LocalDateTime local, ZoneId zone) {
        return FORMAT.format(local.truncatedTo(ChronoUnit.SECONDS).atZone(zone).toOffsetDateTime());
    }

    /**
     * 解析接口传入的时间。必须带时区偏移（或 Z）；为了兼容也接受不带偏移的本地时间，按 {@code zone} 解释。
     *
     * @throws DateTimeParseException 格式不合法
     */
    public static Instant parse(String text, ZoneId zone) {
        String value = text.trim();
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException e) {
            return LocalDateTime.parse(value).atZone(zone).toInstant();
        }
    }
}
