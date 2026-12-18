package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.AfterSaleRefundGateway;
import com.chainstore.order.api.dto.AfterSaleRefundChannelStatus;
import com.chainstore.order.bo.AfterSaleApplicationBO;
import com.chainstore.order.convert.AfterSaleCreateConvert;
import com.chainstore.order.dto.AfterSaleCreateReqDTO;
import com.chainstore.order.dto.AfterSaleCreateRspDTO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.AfterSaleApplyService;
import com.chainstore.order.service.AfterSaleRefundSettlementService;
import com.chainstore.order.service.AfterSaleSubmitService;
import com.chainstore.order.service.ZeroRefundSettlementService;
import com.chainstore.platform.api.MerchantApi;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

@Slf4j
@Service
public class AfterSaleSubmitServiceImpl implements AfterSaleSubmitService {

    private final MerchantApi merchants;
    private final AfterSaleApplyService applyService;
    private final OrderMapper orders;
    private final ZeroRefundSettlementService zeroRefundSettlementService;
    private final ObjectProvider<AfterSaleRefundSettlementService> afterSaleRefundSettlementServiceProvider;
    private final AfterSaleRefundGateway refundGateway;
    private final TransactionTemplate readCommittedTx;

    public AfterSaleSubmitServiceImpl(
            MerchantApi merchants,
            AfterSaleApplyService applyService,
            OrderMapper orders,
            ZeroRefundSettlementService zeroRefundSettlementService,
            ObjectProvider<AfterSaleRefundSettlementService> afterSaleRefundSettlementServiceProvider,
            AfterSaleRefundGateway refundGateway,
            PlatformTransactionManager transactionManager) {
        this.merchants = merchants;
        this.applyService = applyService;
        this.orders = orders;
        this.zeroRefundSettlementService = zeroRefundSettlementService;
        this.afterSaleRefundSettlementServiceProvider = afterSaleRefundSettlementServiceProvider;
        this.refundGateway = refundGateway;
        this.readCommittedTx = new TransactionTemplate(transactionManager);
        this.readCommittedTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readCommittedTx.setReadOnly(false);
    }

    @Override
    public AfterSaleCreateRspDTO submit(String shopCode, long customerId, AfterSaleCreateReqDTO request) {
        long merchantId = merchants.requireOpenShop(shopCode).id();
        return MerchantContext.callAs(merchantId, () -> submitInMerchant(customerId, request));
    }

    private AfterSaleCreateRspDTO submitInMerchant(long customerId, AfterSaleCreateReqDTO request) {
        AfterSaleType type = AfterSaleType.valueOf(request.getType());
        var selections = AfterSaleCreateConvert.selections(request);
        String reason = AfterSaleCreateConvert.normalizeReason(request.getReason());
        String description = AfterSaleCreateConvert.normalizeDescription(request.getDescription());

        // 第一步：独立 READ_COMMITTED 写事务内完成落库与同事务零现金结算或正现金退款单登记。
        SubmittedSale submitted = readCommittedTx.execute(tx -> {
            AfterSaleApplicationBO application = applyService.apply(
                    request.getShopOrderId(), customerId, type, selections, reason, description);
            if (!application.isInitiateRefund()) {
                return new SubmittedSale(application, application.getStatus(), null);
            }
            Long refundAmount = application.getRefundAmount();
            if (refundAmount == null || refundAmount < 0L) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            if (refundAmount == 0L) {
                settleZeroCashApplication(request.getShopOrderId(), customerId, application);
                return new SubmittedSale(application, AfterSaleStatus.REFUNDED, null);
            }
            String refundNo = refundGateway.register(
                    application.getPayOrderId(), application.getAfterSaleId(), refundAmount);
            if (!StringUtils.hasText(refundNo)) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            return new SubmittedSale(application, application.getStatus(), refundNo);
        });
        if (submitted == null) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }

        // 第二步：事务提交后、绝不持库锁下发起正现金渠道退款；渠道暂未成功或异常时保留 REFUNDING 供后续补偿。
        AfterSaleStatus finalStatus = submitted.status();
        if (submitted.refundNo() != null) {
            try {
                AfterSaleRefundChannelStatus channelStatus = refundGateway.execute(
                        submitted.refundNo(),
                        submitted.application().getPayOrderId(),
                        submitted.application().getAfterSaleId(),
                        submitted.application().getRefundAmount());
                if (channelStatus == AfterSaleRefundChannelStatus.SUCCESS) {
                    finalStatus = AfterSaleStatus.REFUNDED;
                }
            } catch (RuntimeException ex) {
                log.warn("顾客售后退款渠道执行暂未完成，已保留 REFUNDING 状态等待回调或查单补偿: afterSaleId={}, refundNo={}",
                        submitted.application().getAfterSaleId(), submitted.refundNo(), ex);
            }
        }
        return AfterSaleCreateConvert.response(submitted.application(), type, finalStatus);
    }

    private void settleZeroCashApplication(long shopOrderId, long customerId, AfterSaleApplicationBO application) {
        Order shop = orders.selectShopOrderByIdOnly(shopOrderId);
        Order pay = application.getPayOrderId() == null ? null : orders.selectPayOrderById(application.getPayOrderId());
        if (shop == null || pay == null || shop.getLocationId() == null
                || shop.getPayAmount() == null || pay.getPayAmount() == null) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (pay.getPayAmount() == 0L && shop.getPayAmount() == 0L) {
            zeroRefundSettlementService.settleApplication(shopOrderId, shop.getLocationId(), customerId, application);
        } else if (pay.getPayAmount() > 0L) {
            afterSaleRefundSettlementServiceProvider.getObject().settleZeroCashRefund(
                    shopOrderId, shop.getLocationId(), customerId, application.getAfterSaleId());
        } else {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }

    private record SubmittedSale(AfterSaleApplicationBO application, AfterSaleStatus status, String refundNo) {
    }
}
