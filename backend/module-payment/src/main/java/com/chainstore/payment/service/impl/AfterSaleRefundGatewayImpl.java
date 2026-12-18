package com.chainstore.payment.service.impl;

import com.chainstore.order.api.AfterSaleRefundGateway;
import com.chainstore.order.api.dto.AfterSaleRefundChannelStatus;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.service.AfterSaleRefundExecutionService;
import com.chainstore.payment.service.AfterSaleRefundService;
import com.chainstore.payment.service.AfterSaleRefundSuccessService;
import java.time.LocalDateTime;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AfterSaleRefundGatewayImpl implements AfterSaleRefundGateway {

    private final AfterSaleRefundService afterSaleRefundService;
    private final AfterSaleRefundExecutionService afterSaleRefundExecutionService;
    private final AfterSaleRefundSuccessService afterSaleRefundSuccessService;

    @Override
    public String register(long payOrderId, long afterSaleId, long amount) {
        return afterSaleRefundService.register(payOrderId, afterSaleId, amount);
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public AfterSaleRefundChannelStatus execute(String refundNo, long payOrderId, long afterSaleId, long amount) {
        return mapStatus(afterSaleRefundExecutionService.execute(refundNo, payOrderId, afterSaleId, amount));
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public AfterSaleRefundChannelStatus reconcile(String refundNo, long payOrderId, long afterSaleId, long amount) {
        return mapStatus(afterSaleRefundExecutionService.reconcile(refundNo, payOrderId, afterSaleId, amount));
    }

    @Override
    public Optional<LocalDateTime> findRefundedAt(String refundNo, long payOrderId, long afterSaleId, long expectedAmount) {
        return afterSaleRefundSuccessService.findRefundedAt(refundNo, payOrderId, afterSaleId, expectedAmount);
    }

    private static AfterSaleRefundChannelStatus mapStatus(RefundStatus status) {
        return switch (status) {
            case PROCESSING -> AfterSaleRefundChannelStatus.PROCESSING;
            case SUCCESS -> AfterSaleRefundChannelStatus.SUCCESS;
            case FAILED -> AfterSaleRefundChannelStatus.FAILED;
        };
    }
}
