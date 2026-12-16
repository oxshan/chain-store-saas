package com.chainstore.order.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.common.error.BizException;
import com.chainstore.common.json.ApiJacksonModule;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.api.dto.PayOrderStatusDTO;
import com.chainstore.order.api.dto.PayOrderSummaryDTO;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class OrderApiContractTest {

    @Test
    void paymentAndTimeoutCallersUsePayOrderIdAndNullableSystemOperator() throws NoSuchMethodException {
        assertThat(OrderPayApi.class.getMethod("getPayOrderForPayment", long.class).getReturnType())
                .isEqualTo(PayOrderSummaryDTO.class);
        assertThat(OrderPayApi.class.getMethod("getPayOrderStatus", long.class).getReturnType())
                .isEqualTo(PayOrderStatusDTO.class);
        assertThat(OrderPayApi.class.getMethod("markPaid", long.class, LocalDateTime.class, String.class).getReturnType())
                .isEqualTo(void.class);
        assertThat(OrderLifecycleApi.class.getMethod("cancelUnpaid", long.class, String.class, String.class, Long.class)
                .getReturnType()).isEqualTo(void.class);
    }

    @Test
    void paySummaryKeepsIdsAndOrderNumberAsStringsAndAmountInCents() {
        PayOrderSummaryDTO summary = PayOrderSummaryDTO.builder()
                .payOrderId(9007199254740993L)
                .payOrderNo("202612151630050001")
                .merchantId(21L)
                .customerId(31L)
                .payAmount(1999L)
                .expiredAt(LocalDateTime.of(2026, 12, 15, 16, 45, 5))
                .status(OrderStatus.CREATED)
                .build();
        JsonMapper mapper = JsonMapper.builder().addModule(new ApiJacksonModule(ZoneId.of("Asia/Shanghai"))).build();
        JsonNode json = mapper.valueToTree(summary);

        assertThat(json.get("payOrderId").isString()).isTrue();
        assertThat(json.get("payOrderId").asString()).isEqualTo("9007199254740993");
        assertThat(json.get("payOrderNo").asString()).isEqualTo("202612151630050001");
        assertThat(json.get("merchantId").isString()).isTrue();
        assertThat(json.get("merchantId").asString()).isEqualTo("21");
        assertThat(json.get("customerId").isString()).isTrue();
        assertThat(json.get("customerId").asString()).isEqualTo("31");
        assertThat(json.get("payAmount").isNumber()).isTrue();
        assertThat(json.get("payAmount").asLong()).isEqualTo(1999L);
        assertThat(json.get("expiredAt").asString()).isEqualTo("2026-12-15T16:45:05+08:00");
        assertThat(json.get("status").asString()).isEqualTo("CREATED");
    }

    @Test
    void payOrderStatusKeepsIdsAsStringsAmountInCentsAndFulfillmentDatesFormatted() {
        PayOrderStatusDTO status = PayOrderStatusDTO.builder()
                .payOrderId(9007199254740993L)
                .payOrderNo("202612151630050001")
                .shopOrderId(9007199254740994L)
                .shopOrderNo("202612151630050002")
                .merchantId(21L)
                .customerId(31L)
                .payAmount(2990L)
                .status(OrderStatus.PAID)
                .expiredAt(null)
                .paidAt(LocalDateTime.of(2026, 12, 15, 16, 35, 0))
                .fulfillmentType("PICKUP")
                .pickupLocationName("静安旗舰店")
                .pickupDate(LocalDate.of(2026, 12, 16))
                .pickupSlotStart(LocalTime.of(10, 0))
                .pickupSlotEnd(LocalTime.of(11, 0))
                .expectedShipDate(null)
                .build();
        JsonMapper mapper = JsonMapper.builder().addModule(new ApiJacksonModule(ZoneId.of("Asia/Shanghai"))).build();
        JsonNode json = mapper.valueToTree(status);

        assertThat(json.get("payOrderId").isString()).isTrue();
        assertThat(json.get("payOrderId").asString()).isEqualTo("9007199254740993");
        assertThat(json.get("shopOrderId").isString()).isTrue();
        assertThat(json.get("shopOrderId").asString()).isEqualTo("9007199254740994");
        assertThat(json.get("merchantId").isString()).isTrue();
        assertThat(json.get("customerId").isString()).isTrue();
        assertThat(json.get("payAmount").isNumber()).isTrue();
        assertThat(json.get("payAmount").asLong()).isEqualTo(2990L);
        assertThat(json.get("status").asString()).isEqualTo("PAID");
        assertThat(json.get("paidAt").asString()).isEqualTo("2026-12-15T16:35:00+08:00");
        assertThat(json.get("fulfillmentType").asString()).isEqualTo("PICKUP");
        assertThat(json.get("pickupLocationName").asString()).isEqualTo("静安旗舰店");
        assertThat(json.get("pickupDate").asString()).isEqualTo("2026-12-16");
    }

    @Test
    void orderErrorsUseUniqueBusinessCodesInModule16() {
        assertThat(OrderErrorCode.values()).extracting(OrderErrorCode::code).doesNotHaveDuplicates();
        for (OrderErrorCode error : OrderErrorCode.values()) {
            assertThat(error.code() / 1000).isIn(160, 162, 163);
            assertThat(error.httpStatus()).isEqualTo(200);
            assertThat(error.msg()).isNotBlank();
        }
    }

    @Test
    void paymentCompensationAndTimeoutRetriesHaveDistinctSignals() {
        BizException canceled = new BizException(OrderErrorCode.ORDER_ALREADY_CANCELED);
        assertThat(canceled.errorCode()).isSameAs(OrderErrorCode.ORDER_ALREADY_CANCELED);
        assertThat(canceled.code()).isEqualTo(163004);
        assertThat(OrderErrorCode.ORDER_NOT_FOUND.code()).isEqualTo(163001);
        assertThat(OrderErrorCode.ORDER_STATUS_CONFLICT.code()).isEqualTo(163003);
        assertThat(OrderErrorCode.ORDER_CANCEL_NOT_ALLOWED.code()).isEqualTo(162009);
        assertThat(OrderErrorCode.ORDER_NOT_EXPIRED.code()).isEqualTo(162011);
    }
}
