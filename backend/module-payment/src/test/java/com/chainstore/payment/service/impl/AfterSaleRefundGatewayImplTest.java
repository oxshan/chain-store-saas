package com.chainstore.payment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.order.api.dto.AfterSaleRefundChannelStatus;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.service.AfterSaleRefundExecutionService;
import com.chainstore.payment.service.AfterSaleRefundService;
import com.chainstore.payment.service.AfterSaleRefundSuccessService;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AfterSaleRefundGatewayImplTest {

    private final AfterSaleRefundService registration = mock(AfterSaleRefundService.class);
    private final AfterSaleRefundExecutionService execution = mock(AfterSaleRefundExecutionService.class);
    private final AfterSaleRefundSuccessService success = mock(AfterSaleRefundSuccessService.class);
    private final AfterSaleRefundGatewayImpl gateway =
            new AfterSaleRefundGatewayImpl(registration, execution, success);

    @Test
    void delegatesRegisterExecuteReconcileAndFindRefundedAt() {
        LocalDateTime refundedAt = LocalDateTime.of(2026, 12, 19, 10, 0);
        when(registration.register(1L, 2L, 50L)).thenReturn("RF001");
        when(execution.execute("RF001", 1L, 2L, 50L)).thenReturn(RefundStatus.PROCESSING);
        when(execution.reconcile("RF001", 1L, 2L, 50L)).thenReturn(RefundStatus.SUCCESS);
        when(success.findRefundedAt("RF001", 1L, 2L, 50L)).thenReturn(Optional.of(refundedAt));

        assertThat(gateway.register(1L, 2L, 50L)).isEqualTo("RF001");
        assertThat(gateway.execute("RF001", 1L, 2L, 50L)).isEqualTo(AfterSaleRefundChannelStatus.PROCESSING);
        assertThat(gateway.reconcile("RF001", 1L, 2L, 50L)).isEqualTo(AfterSaleRefundChannelStatus.SUCCESS);
        assertThat(gateway.findRefundedAt("RF001", 1L, 2L, 50L)).contains(refundedAt);

        when(execution.reconcile("RF002", 1L, 3L, 50L)).thenReturn(RefundStatus.FAILED);
        assertThat(gateway.reconcile("RF002", 1L, 3L, 50L)).isEqualTo(AfterSaleRefundChannelStatus.FAILED);

        verify(registration).register(1L, 2L, 50L);
        verify(execution).execute("RF001", 1L, 2L, 50L);
        verify(execution).reconcile("RF001", 1L, 2L, 50L);
        verify(success).findRefundedAt("RF001", 1L, 2L, 50L);
    }
}
