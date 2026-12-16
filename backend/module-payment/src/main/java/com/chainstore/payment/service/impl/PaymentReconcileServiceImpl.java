package com.chainstore.payment.service.impl;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.payment.api.ChannelOrder;
import com.chainstore.payment.api.ChannelTradeStatus;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.config.PaymentReconcileProperties;
import com.chainstore.payment.enums.PaymentCloseReason;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.service.PaymentReconcileService;
import com.chainstore.payment.service.PaymentSettlementService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentReconcileServiceImpl implements PaymentReconcileService {

    private final PayPaymentMapper payments;
    private final ObjectProvider<PaymentChannel> paymentChannelProvider;
    private final PaymentSettlementService settlementService;
    private final PaymentReconcileProperties properties;
    private final Clock clock;

    @Override
    public int reconcilePendingPayments() {
        PaymentChannel channel = paymentChannelProvider.getIfAvailable();
        if (channel == null) {
            return 0;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime cutoff = now.minusSeconds(properties.minAgeSeconds());
        List<PayPayment> pending = payments.selectCreatedForReconcile(cutoff, properties.batchSize());
        int synced = 0;
        for (PayPayment payment : pending) {
            try {
                ChannelOrder order = channel.queryOrder(payment.getSubMchid(), payment.getPayNo());
                if (order == null || order.status() == null) {
                    continue;
                }
                if (order.status() == ChannelTradeStatus.PAID) {
                    settlementService.settlePaidPayment(payment.getMerchantId(), order);
                    synced++;
                } else if (order.status() == ChannelTradeStatus.CLOSED) {
                    MerchantContext.runAs(payment.getMerchantId(), () -> payments.markClosedFromCreated(
                            payment.getId(), PaymentCloseReason.TIMEOUT, null, null, null, LocalDateTime.now(clock)));
                    synced++;
                }
            } catch (RuntimeException e) {
                log.warn("payment.reconcile.item_failed merchantId={} payOrderId={} payNo={} err={}",
                        payment.getMerchantId(), payment.getPayOrderId(), payment.getPayNo(), e.getMessage());
            }
        }
        if (synced > 0) {
            log.info("payment.reconcile.batch scanned={} synced={}", pending.size(), synced);
        }
        return synced;
    }
}
