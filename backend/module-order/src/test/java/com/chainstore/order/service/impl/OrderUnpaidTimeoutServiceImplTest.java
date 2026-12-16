package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.INVALID_CANCEL_REQUEST;
import static com.chainstore.order.api.OrderErrorCode.ORDER_CANCEL_NOT_ALLOWED;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_EXPIRED;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.OrderLifecycleApi;
import com.chainstore.order.enums.TimeoutCancelOutcome;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class OrderUnpaidTimeoutServiceImplTest {

    private final OrderLifecycleApi orderLifecycleApi = mock(OrderLifecycleApi.class);
    private final OrderUnpaidTimeoutServiceImpl service = new OrderUnpaidTimeoutServiceImpl(orderLifecycleApi);

    @Test
    void handleUnpaidTimeoutSetsMerchantContextAndReturnsCanceled() {
        AtomicReference<Long> capturedMerchant = new AtomicReference<>();
        doAnswer(inv -> {
            capturedMerchant.set(MerchantContext.get());
            return null;
        }).when(orderLifecycleApi).cancelUnpaid(1001L, "TIMEOUT", "SYSTEM", null);

        TimeoutCancelOutcome outcome = service.handleUnpaidTimeout(88L, 1001L);

        assertThat(outcome).isEqualTo(TimeoutCancelOutcome.CANCELED);
        assertThat(capturedMerchant.get()).isEqualTo(88L);
        assertThat(MerchantContext.get()).isNull();
        verify(orderLifecycleApi).cancelUnpaid(1001L, "TIMEOUT", "SYSTEM", null);
    }

    @Test
    void handleUnpaidTimeoutMapsCancelNotAllowedAndNotFoundToAlreadyTerminal() {
        doThrow(new BizException(ORDER_CANCEL_NOT_ALLOWED))
                .when(orderLifecycleApi).cancelUnpaid(2001L, "TIMEOUT", "SYSTEM", null);
        doThrow(new BizException(ORDER_NOT_FOUND))
                .when(orderLifecycleApi).cancelUnpaid(2002L, "TIMEOUT", "SYSTEM", null);

        assertThat(service.handleUnpaidTimeout(88L, 2001L)).isEqualTo(TimeoutCancelOutcome.ALREADY_TERMINAL);
        assertThat(service.handleUnpaidTimeout(88L, 2002L)).isEqualTo(TimeoutCancelOutcome.ALREADY_TERMINAL);
    }

    @Test
    void handleUnpaidTimeoutMapsNotExpiredAndStatusConflict() {
        doThrow(new BizException(ORDER_NOT_EXPIRED))
                .when(orderLifecycleApi).cancelUnpaid(3001L, "TIMEOUT", "SYSTEM", null);
        doThrow(new BizException(ORDER_STATUS_CONFLICT))
                .when(orderLifecycleApi).cancelUnpaid(3002L, "TIMEOUT", "SYSTEM", null);

        assertThat(service.handleUnpaidTimeout(88L, 3001L)).isEqualTo(TimeoutCancelOutcome.NOT_YET_EXPIRED);
        assertThat(service.handleUnpaidTimeout(88L, 3002L)).isEqualTo(TimeoutCancelOutcome.CONFLICT_RETRY);
    }

    @Test
    void handleUnpaidTimeoutRethrowsUnexpectedBizException() {
        doThrow(new BizException(INVALID_CANCEL_REQUEST))
                .when(orderLifecycleApi).cancelUnpaid(4001L, "TIMEOUT", "SYSTEM", null);

        assertThatThrownBy(() -> service.handleUnpaidTimeout(88L, 4001L))
                .isInstanceOf(BizException.class)
                .extracting(ex -> ((BizException) ex).errorCode())
                .isEqualTo(INVALID_CANCEL_REQUEST);
    }
}
