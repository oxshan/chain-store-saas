package com.chainstore.common.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ApiJacksonModuleTest {

    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private final JsonMapper mapper = JsonMapper.builder().addModule(new ApiJacksonModule(SHANGHAI)).build();

    record Ids(Long id, long merchantId, List<Long> skuIds, Map<String, Long> byName, Long missing) {
    }

    record Money(Long payAmount, long price, Long unitPrice, long amount, Long refundAmount,
                 @JsonFormat(shape = JsonFormat.Shape.NUMBER) long stockQty, Long pricedItemId) {
    }

    record Times(Instant instant, OffsetDateTime offset, ZonedDateTime zoned, LocalDateTime local, Date date, LocalDate day) {
    }

    @Test
    void longIdsAreStringsSoJavascriptKeepsPrecision() {
        long big = 9007199254740993L; // 2^53 + 1，JS Number 表示不了
        JsonNode json = mapper.valueToTree(new Ids(big, 7L, List.of(big, 2L), Map.of("a", big), null));

        assertThat(json.get("id").isString()).isTrue();
        assertThat(json.get("id").asString()).isEqualTo("9007199254740993");
        assertThat(json.get("merchantId").asString()).isEqualTo("7");
        assertThat(json.get("merchantId").isString()).isTrue();
        assertThat(json.get("skuIds").get(0).isString()).isTrue();
        assertThat(json.get("skuIds").get(0).asString()).isEqualTo("9007199254740993");
        assertThat(json.get("byName").get("a").isString()).isTrue();
    }

    @Test
    void nullFieldsAreKeptNotOmitted() {
        JsonNode json = mapper.valueToTree(new Ids(1L, 2L, null, null, null));

        assertThat(json.has("missing")).isTrue();
        assertThat(json.get("missing").isNull()).isTrue();
        assertThat(json.has("skuIds")).isTrue();
    }

    @Test
    void amountsAndPricesStayNumbers() {
        JsonNode json = mapper.valueToTree(new Money(1999L, 500L, 250L, 100L, null, 42L, 77L));

        assertThat(json.get("payAmount").isNumber()).isTrue();
        assertThat(json.get("payAmount").asLong()).isEqualTo(1999L);
        assertThat(json.get("price").isNumber()).isTrue();
        assertThat(json.get("unitPrice").isNumber()).isTrue();
        assertThat(json.get("amount").isNumber()).isTrue();
        assertThat(json.get("refundAmount").isNull()).isTrue();
    }

    @Test
    void explicitNumberShapeKeepsNumber() {
        JsonNode json = mapper.valueToTree(new Money(1L, 1L, 1L, 1L, 1L, 42L, 77L));

        assertThat(json.get("stockQty").isNumber()).isTrue();
    }

    @Test
    void nameMerelyContainingPriceIsStillTreatedAsId() {
        JsonNode json = mapper.valueToTree(new Money(1L, 1L, 1L, 1L, 1L, 42L, 77L));

        assertThat(json.get("pricedItemId").isString()).isTrue();
    }

    @Test
    void rootLongAndIntegerTypes() {
        assertThat(mapper.writeValueAsString(123L)).isEqualTo("\"123\"");
        assertThat(mapper.writeValueAsString(123)).isEqualTo("123");
    }

    @Test
    void stringIdsFromClientsAreReadBackAsLong() {
        Ids ids = mapper.readValue("{\"id\":\"9007199254740993\",\"merchantId\":\"7\",\"skuIds\":[\"1\",2]}", Ids.class);

        assertThat(ids.id()).isEqualTo(9007199254740993L);
        assertThat(ids.merchantId()).isEqualTo(7L);
        assertThat(ids.skuIds()).containsExactly(1L, 2L);
    }

    @Test
    void pageTotalIsNumberAndEnvelopeKeepsNullData() {
        JsonNode page = mapper.valueToTree(new PageResult<>(List.of(1L), 1, 20, 135));
        JsonNode envelope = mapper.valueToTree(ApiResponse.ok());

        assertThat(page.get("total").isNumber()).isTrue();
        assertThat(page.get("total").asLong()).isEqualTo(135);
        assertThat(page.get("list").get(0).asString()).isEqualTo("1");
        assertThat(envelope.get("code").asInt()).isZero();
        assertThat(envelope.get("msg").asString()).isEqualTo("ok");
        assertThat(envelope.has("data")).isTrue();
        assertThat(envelope.has("traceId")).isTrue();
    }

    @Test
    void allTimeTypesAreIso8601WithShanghaiOffset() {
        Instant instant = Instant.parse("2026-12-15T08:30:00Z");
        JsonNode json = mapper.valueToTree(new Times(
                instant,
                instant.atOffset(ZoneOffset.UTC),
                instant.atZone(ZoneId.of("America/New_York")),
                LocalDateTime.of(2026, 12, 15, 16, 30, 0),
                Date.from(instant),
                LocalDate.of(2026, 12, 15)));

        String expected = "2026-12-15T16:30:00+08:00";
        assertThat(json.get("instant").asString()).isEqualTo(expected);
        assertThat(json.get("offset").asString()).isEqualTo(expected);
        assertThat(json.get("zoned").asString()).isEqualTo(expected);
        assertThat(json.get("local").asString()).isEqualTo(expected);
        assertThat(json.get("date").asString()).isEqualTo(expected);
        assertThat(json.get("day").asString()).isEqualTo("2026-12-15");
    }

    @Test
    void fractionalSecondsAreDropped() {
        String json = mapper.writeValueAsString(LocalDateTime.of(2026, 1, 2, 3, 4, 5, 678_000_000));

        assertThat(json).isEqualTo("\"2026-01-02T03:04:05+08:00\"");
    }

    @Test
    void utcZoneIsWrittenAsExplicitOffset() {
        JsonMapper utc = JsonMapper.builder().addModule(new ApiJacksonModule(ZoneOffset.UTC)).build();

        assertThat(utc.writeValueAsString(Instant.parse("2026-12-15T08:30:00Z"))).isEqualTo("\"2026-12-15T08:30:00+00:00\"");
    }

    @Test
    void timesWithAnyOffsetAreParsedToTheSameInstant() {
        Times fromShanghai = mapper.readValue(
                "{\"instant\":\"2026-12-15T16:30:00+08:00\",\"local\":\"2026-12-15T16:30:00+08:00\",\"offset\":\"2026-12-15T16:30:00+08:00\"}",
                Times.class);
        Times fromUtc = mapper.readValue(
                "{\"instant\":\"2026-12-15T08:30:00Z\",\"local\":\"2026-12-15T08:30:00Z\",\"offset\":\"2026-12-15T08:30:00.000Z\"}",
                Times.class);

        Instant expected = Instant.parse("2026-12-15T08:30:00Z");
        assertThat(fromShanghai.instant()).isEqualTo(expected);
        assertThat(fromUtc.instant()).isEqualTo(expected);
        // LocalDateTime 一律换算成业务时区的本地时间
        assertThat(fromShanghai.local()).isEqualTo(LocalDateTime.of(2026, 12, 15, 16, 30));
        assertThat(fromUtc.local()).isEqualTo(LocalDateTime.of(2026, 12, 15, 16, 30));
        assertThat(fromUtc.offset().toInstant()).isEqualTo(expected);
        assertThat(fromShanghai.zoned()).isNull();
    }

    @Test
    void localTimeWithoutOffsetIsInterpretedInBusinessZone() {
        Times times = mapper.readValue("{\"instant\":\"2026-12-15T16:30:00\"}", Times.class);

        assertThat(times.instant()).isEqualTo(Instant.parse("2026-12-15T08:30:00Z"));
    }

    @Test
    void malformedOrNumericTimeIsRejected() {
        assertThatThrownBy(() -> mapper.readValue("{\"instant\":\"yesterday\"}", Times.class))
                .isInstanceOf(JacksonException.class);
        assertThatThrownBy(() -> mapper.readValue("{\"instant\":1765787400000}", Times.class))
                .isInstanceOf(JacksonException.class);
    }
}
