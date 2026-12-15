package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.order.api.OrderErrorCode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OrderFulfillmentTimeTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 16, 10, 15, 1);

    @Test
    void inStockItemsAllowPickupNowAndHaveNoExpectedShipDate() {
        OrderFulfillmentTime time = OrderFulfillmentTime.calculate(NOW, List.of(0, 0));

        assertThat(time.earliestPickupTime()).isEqualTo(NOW);
        assertThat(time.expectedShipDate()).isNull();
        time.validatePickupSlot(NOW.toLocalDate(), NOW.toLocalTime(), LocalTime.NOON);
    }

    @Test
    void longestLeadPreservesSecondsAndAllowsPickupExactlyAtReadyTime() {
        OrderFulfillmentTime time = OrderFulfillmentTime.calculate(NOW, List.of(0, 240, 90));

        assertThat(time.earliestPickupTime()).isEqualTo(LocalDateTime.of(2026, 12, 16, 14, 15, 1));
        assertThat(time.expectedShipDate()).isEqualTo(LocalDate.of(2026, 12, 16));
        time.validatePickupSlot(NOW.toLocalDate(), LocalTime.of(14, 15, 1), LocalTime.of(15, 0));
    }

    @Test
    void rejectsStartOneSecondEarlyEvenWhenSlotEndsAfterReadyTime() {
        OrderFulfillmentTime time = OrderFulfillmentTime.calculate(NOW, List.of(240));

        assertThatThrownBy(() -> time.validatePickupSlot(NOW.toLocalDate(), LocalTime.of(14, 15), LocalTime.of(15, 0)))
                .isInstanceOfSatisfying(BizException.class,
                        error -> assertThat(error.errorCode()).isEqualTo(OrderErrorCode.PICKUP_TOO_EARLY));
    }

    @Test
    void comparesDatesAcrossMidnightAndUsesReadyDateForShipping() {
        LocalDateTime evening = LocalDateTime.of(2026, 12, 31, 23, 40);
        OrderFulfillmentTime time = OrderFulfillmentTime.calculate(evening, List.of(10, 45, 0));

        assertThat(time.earliestPickupTime()).isEqualTo(LocalDateTime.of(2027, 1, 1, 0, 25));
        assertThat(time.expectedShipDate()).isEqualTo(LocalDate.of(2027, 1, 1));
        assertThatThrownBy(() -> time.validatePickupSlot(evening.toLocalDate(), LocalTime.of(23, 45), LocalTime.MAX))
                .isInstanceOfSatisfying(BizException.class,
                        error -> assertThat(error.errorCode()).isEqualTo(OrderErrorCode.PICKUP_TOO_EARLY));
        time.validatePickupSlot(LocalDate.of(2027, 1, 2), LocalTime.MIDNIGHT, LocalTime.of(1, 0));
    }

    @ParameterizedTest
    @CsvSource({
            ", 09:00, 10:00",
            "2026-12-16, , 10:00",
            "2026-12-16, 09:00, ",
            "2026-12-16, 09:00, 09:00",
            "2026-12-16, 09:00, 08:00"
    })
    void rejectsMissingOrInvalidSlotBeforeCheckingLeadTime(LocalDate date, LocalTime start, LocalTime end) {
        OrderFulfillmentTime time = OrderFulfillmentTime.calculate(NOW, List.of(0));

        assertThatThrownBy(() -> time.validatePickupSlot(date, start, end))
                .isInstanceOfSatisfying(BizException.class,
                        error -> assertThat(error.errorCode()).isEqualTo(OrderErrorCode.PICKUP_SLOT_REQUIRED));
    }

    @Test
    void supportsThirtyDayProductLead() {
        OrderFulfillmentTime time = OrderFulfillmentTime.calculate(NOW, List.of(43_200));

        assertThat(time.earliestPickupTime()).isEqualTo(LocalDateTime.of(2027, 1, 15, 10, 15, 1));
        assertThat(time.expectedShipDate()).isEqualTo(LocalDate.of(2027, 1, 15));
    }

    @Test
    void rejectsEmptyOrderAndNegativeLead() {
        assertThatIllegalArgumentException().isThrownBy(() -> OrderFulfillmentTime.calculate(NOW, List.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> OrderFulfillmentTime.calculate(NOW, List.of(60, -1)));
    }
}
