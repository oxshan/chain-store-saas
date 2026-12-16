package com.chainstore.order.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.json.ApiJacksonModule;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.enums.OrderFulfillmentType;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class OrderCreateContractTest {

    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();
    private static final JsonMapper JSON = JsonMapper.builder()
            .addModule(new ApiJacksonModule(ZoneId.of("Asia/Shanghai"))).build();
    private static final String EXPRESS = """
            {"storeId":"9007199254740993","fulfillmentType":"EXPRESS","addressId":"9007199254740994",
             "cartItemIds":["9007199254740995"],"memberCouponId":"9007199254740996",
             "requestedPoints":2147483647,"clientExpectedPayAmount":4294967296}
            """;
    private static final String PICKUP = """
            {"storeId":"1","fulfillmentType":"PICKUP","pickupDate":"2026-12-20",
             "pickupSlotStart":"09:00","pickupSlotEnd":"09:30",
             "items":[{"hqSkuId":"9007199254740997","qty":999,"options":[{"optionId":"2","value":"少糖"}]}]}
            """;

    @AfterAll
    static void closeValidatorFactory() {
        FACTORY.close();
    }

    @Test
    void cartCheckoutPreservesSnowflakesAndAcceptsOnlyCheckoutFields() {
        OrderCreateReqDTO request = JSON.readValue(EXPRESS, OrderCreateReqDTO.class);
        assertThat(VALIDATOR.validate(request)).isEmpty();
        JsonNode json = JSON.valueToTree(request);
        assertThat(json.propertyNames()).containsExactlyInAnyOrder("storeId", "fulfillmentType", "cartItemIds",
                "items", "memberCouponId", "requestedPoints", "addressId", "pickupDate", "pickupSlotStart",
                "pickupSlotEnd", "buyerRemark", "clientExpectedPayAmount");
        assertThat(json.get("storeId").stringValue()).isEqualTo("9007199254740993");
        assertThat(json.get("addressId").stringValue()).isEqualTo("9007199254740994");
        assertThat(json.get("cartItemIds").get(0).stringValue()).isEqualTo("9007199254740995");
        assertThat(json.get("memberCouponId").stringValue()).isEqualTo("9007199254740996");
        assertThat(json.get("requestedPoints").intValue()).isEqualTo(Integer.MAX_VALUE);
        assertThat(json.get("clientExpectedPayAmount").longValue()).isEqualTo(4294967296L);
    }

    @Test
    void clientIdentityPriceFreightAndProvinceCannotSupplyCheckoutData() {
        OrderCreateReqDTO request = JSON.readValue("""
                {"merchantId":"1","customerId":"2","memberId":"3","provinceCode":"310000",
                 "fulfillmentType":"EXPRESS","payAmount":0,"freightAmount":0,
                 "items":[{"hqSkuId":"4","qty":1,"price":0}]}
                """, OrderCreateReqDTO.class);
        assertInvalid(request, "storeId", "expressValid");
        assertThat(request.getClientExpectedPayAmount()).isNull();
        JsonNode json = JSON.valueToTree(request);
        assertThat(json.propertyNames()).doesNotContain("merchantId", "customerId", "memberId",
                "provinceCode", "payAmount", "freightAmount");
        assertThat(json.get("items").get(0).propertyNames()).containsExactlyInAnyOrder("hqSkuId", "qty", "options");
        request.setFulfillmentType(null);
        assertInvalid(request, "storeId", "fulfillmentType");
    }

    @Test
    void pickupUsesPreviewLinesAndOptionalExpectedAmount() {
        OrderCreateReqDTO request = JSON.readValue(PICKUP, OrderCreateReqDTO.class);
        assertThat(request.getPickupDate()).isEqualTo(LocalDate.of(2026, 12, 20));
        assertThat(request.getPickupSlotStart()).isEqualTo(LocalTime.of(9, 0));
        assertThat(request.getPickupSlotEnd()).isEqualTo(LocalTime.of(9, 30));
        assertThat(request.getItems().getFirst().getHqSkuId()).isEqualTo(9007199254740997L);
        assertThat(request.getClientExpectedPayAmount()).isNull();
        assertThat(VALIDATOR.validate(request)).isEmpty();
        request.setClientExpectedPayAmount(0L);
        request.setRequestedPoints(0);
        request.setBuyerRemark("字".repeat(255));
        assertThat(VALIDATOR.validate(request)).isEmpty();
        request.setBuyerRemark("字".repeat(256));
        assertInvalid(request, "buyerRemark");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"cartItemIds\":[]}", "{\"items\":[]}", "{\"cartItemIds\":[null]}",
            "{\"cartItemIds\":[0]}", "{\"cartItemIds\":[\"1\",\"1\"]}", "{\"items\":[null]}",
            "{\"items\":[{\"hqSkuId\":0,\"qty\":1}]}", "{\"items\":[{\"hqSkuId\":1,\"qty\":1000}]}",
            "{\"items\":[{\"hqSkuId\":1,\"qty\":1,\"options\":[{\"optionId\":1,\"value\":\" \"}]}]}",
            "{\"cartItemIds\":[1],\"items\":[{\"hqSkuId\":1,\"qty\":1}]}"})
    void rejectsMissingMixedDuplicateOrInvalidSources(String source) {
        OrderCreateReqDTO request = JSON.readValue(source, OrderCreateReqDTO.class);
        request.setStoreId(1L);
        request.setFulfillmentType(OrderFulfillmentType.EXPRESS);
        request.setAddressId(2L);
        assertThat(VALIDATOR.validate(request)).isNotEmpty();
    }

    @Test
    void rejectsInvalidIdsPointsAndAmounts() {
        OrderCreateReqDTO request = JSON.readValue(EXPRESS, OrderCreateReqDTO.class);
        request.setStoreId(0L);
        request.setAddressId(-1L);
        request.setMemberCouponId(0L);
        request.setRequestedPoints(-1);
        request.setClientExpectedPayAmount(-1L);
        assertInvalid(request, "storeId", "addressId", "memberCouponId", "requestedPoints", "clientExpectedPayAmount");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"clientExpectedPayAmount\":1.9", "\"clientExpectedPayAmount\":\"1\"",
            "\"clientExpectedPayAmount\":9223372036854775808", "\"requestedPoints\":0.1",
            "\"items\":[{\"hqSkuId\":1,\"qty\":1.5}]"})
    void rejectsCoercionAndOverflow(String field) {
        assertThatThrownBy(() -> JSON.readValue("{" + field + "}", OrderCreateReqDTO.class))
                .isInstanceOf(JacksonException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"pickupDate", "pickupSlotStart", "pickupSlotEnd"})
    void eachPickupFieldIsRequiredForPickupAndForbiddenForExpress(String field) {
        var pickup = JSON.readTree(PICKUP).asObject();
        var express = JSON.readTree(EXPRESS).asObject();
        express.set(field, pickup.remove(field));
        assertInvalid(JSON.treeToValue(pickup, OrderCreateReqDTO.class), "pickupValid");
        assertInvalid(JSON.treeToValue(express, OrderCreateReqDTO.class), "expressValid");
    }

    @Test
    void addressIsExclusiveToExpressAndPickupIntervalMustIncrease() {
        OrderCreateReqDTO express = JSON.readValue(EXPRESS, OrderCreateReqDTO.class);
        express.setAddressId(null);
        assertInvalid(express, "expressValid");
        OrderCreateReqDTO pickup = JSON.readValue(PICKUP, OrderCreateReqDTO.class);
        pickup.setAddressId(2L);
        assertInvalid(pickup, "pickupValid");
        pickup.setAddressId(null);
        pickup.setPickupSlotEnd(pickup.getPickupSlotStart());
        assertInvalid(pickup, "pickupValid");
        pickup.setPickupSlotEnd(LocalTime.of(8, 59));
        assertInvalid(pickup, "pickupValid");
    }

    @Test
    void returnsBothOrdersWithNumericCentsAndShanghaiExpiryOrPaidZero() {
        OrderCreateRspDTO response = OrderCreateRspDTO.builder()
                .payOrderId(9007199254740993L).payOrderNo("202612160000000001")
                .shopOrderId(9007199254740995L).shopOrderNo("202612160000000002")
                .payAmount(1200L).status(OrderStatus.CREATED)
                .expiredAt(LocalDateTime.of(2026, 12, 16, 10, 15)).build();
        JsonNode created = JSON.valueToTree(response);
        assertThat(created.size()).isEqualTo(7);
        assertThat(created.get("payOrderId").stringValue()).isEqualTo("9007199254740993");
        assertThat(created.get("shopOrderId").stringValue()).isEqualTo("9007199254740995");
        assertThat(created.get("payOrderNo").stringValue()).isEqualTo("202612160000000001");
        assertThat(created.get("shopOrderNo").stringValue()).isEqualTo("202612160000000002");
        assertThat(created.get("payAmount").longValue()).isEqualTo(1200L);
        assertThat(created.get("status").stringValue()).isEqualTo("CREATED");
        assertThat(created.get("expiredAt").stringValue()).isEqualTo("2026-12-16T10:15:00+08:00");

        response.setPayAmount(0L);
        response.setStatus(OrderStatus.PAID);
        response.setExpiredAt(null);
        JsonNode paid = JSON.valueToTree(response);
        assertThat(paid.get("payAmount").isIntegralNumber()).isTrue();
        assertThat(paid.get("payAmount").longValue()).isZero();
        assertThat(paid.get("status").stringValue()).isEqualTo("PAID");
        assertThat(paid.get("expiredAt").isNull()).isTrue();
    }

    private static void assertInvalid(OrderCreateReqDTO request, String... fields) {
        assertThat(VALIDATOR.validate(request)).extracting(violation -> violation.getPropertyPath().toString())
                .containsExactlyInAnyOrder(fields);
    }
}
