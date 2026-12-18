package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.order.api.AfterSaleRefundGateway;
import com.chainstore.order.bo.AfterSaleReceiptBO;
import com.chainstore.order.mapper.AfterSaleReceiptMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.AfterSaleConfirmReceiptService;
import com.chainstore.order.service.AfterSaleReceiptService;
import com.chainstore.order.service.AfterSaleRefundSettlementService;
import com.chainstore.order.service.ZeroRefundSettlementService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

@Slf4j
@Service
public class AfterSaleConfirmReceiptServiceImpl implements AfterSaleConfirmReceiptService {

    private final AfterSaleReceiptService receiptService;
    private final AfterSaleReceiptMapper receiptMapper;
    private final OrderMapper orders;
    private final ZeroRefundSettlementService zeroRefundSettlementService;
    private final ObjectProvider<AfterSaleRefundSettlementService> afterSaleRefundSettlementServiceProvider;
    private final AfterSaleRefundGateway refundGateway;
    private final TransactionTemplate readCommittedTx;

    public AfterSaleConfirmReceiptServiceImpl(
            AfterSaleReceiptService receiptService,
            AfterSaleReceiptMapper receiptMapper,
            OrderMapper orders,
            ZeroRefundSettlementService zeroRefundSettlementService,
            ObjectProvider<AfterSaleRefundSettlementService> afterSaleRefundSettlementServiceProvider,
            AfterSaleRefundGateway refundGateway,
            PlatformTransactionManager transactionManager) {
        this.receiptService = receiptService;
        this.receiptMapper = receiptMapper;
        this.orders = orders;
        this.zeroRefundSettlementService = zeroRefundSettlementService;
        this.afterSaleRefundSettlementServiceProvider = afterSaleRefundSettlementServiceProvider;
        this.refundGateway = refundGateway;
        this.readCommittedTx = new TransactionTemplate(transactionManager);
        this.readCommittedTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readCommittedTx.setReadOnly(false);
    }

    @Override
    public void confirmReceipt(long afterSaleId) {
        // 第一步：独立 READ_COMMITTED 写事务内完成验货流转与同事务零现金结算或正现金退款单登记。
        PendingRefund pending = readCommittedTx.execute(tx -> {
            AfterSaleReceiptBO receipt = receiptService.confirmReceipt(afterSaleId);
            if (!receipt.isInitiateRefund()) {
                return null;
            }
            Long refundAmount = receipt.getRefundAmount();
            if (refundAmount == null || refundAmount < 0L) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            if (refundAmount == 0L) {
                settleZeroCashReceipt(receipt);
                return null;
            }
            String refundNo = refundGateway.register(
                    receipt.getPayOrderId(), receipt.getAfterSaleId(), refundAmount);
            if (!StringUtils.hasText(refundNo)) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            return new PendingRefund(refundNo, receipt.getPayOrderId(), receipt.getAfterSaleId(), refundAmount);
        });

        // 第二步：事务提交后、绝不持库锁下发起正现金渠道退款；渠道暂未成功或异常时保留 REFUNDING 供后续补偿。
        if (pending != null) {
            try {
                refundGateway.execute(
                        pending.refundNo(), pending.payOrderId(), pending.afterSaleId(), pending.refundAmount());
            } catch (RuntimeException ex) {
                log.warn("商户确认收货后渠道退款执行暂未完成，已保留 REFUNDING 状态等待回调或查单补偿: afterSaleId={}, refundNo={}",
                        pending.afterSaleId(), pending.refundNo(), ex);
            }
        }
    }

    private void settleZeroCashReceipt(AfterSaleReceiptBO receipt) {
        Order located = receiptMapper.findShop(receipt.getAfterSaleId());
        Order shop = located == null || located.getId() == null ? null : orders.selectShopOrderByIdOnly(located.getId());
        Order pay = receipt.getPayOrderId() == null ? null : orders.selectPayOrderById(receipt.getPayOrderId());
        if (shop == null || pay == null || shop.getLocationId() == null || shop.getCustomerId() == null
                || shop.getPayAmount() == null || pay.getPayAmount() == null) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (pay.getPayAmount() == 0L && shop.getPayAmount() == 0L) {
            zeroRefundSettlementService.settleReceipt(
                    shop.getId(), shop.getLocationId(), shop.getCustomerId(), receipt);
        } else if (pay.getPayAmount() > 0L) {
            afterSaleRefundSettlementServiceProvider.getObject().settleZeroCashRefund(
                    shop.getId(), shop.getLocationId(), shop.getCustomerId(), receipt.getAfterSaleId());
        } else {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }

    private record PendingRefund(String refundNo, long payOrderId, long afterSaleId, long refundAmount) {
    }
}
