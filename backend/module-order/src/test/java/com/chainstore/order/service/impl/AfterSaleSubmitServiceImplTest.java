package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.AfterSaleRefundGateway;
import com.chainstore.order.api.dto.AfterSaleRefundChannelStatus;
import com.chainstore.order.bo.AfterSaleApplicationBO;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.dto.AfterSaleCreateItemReqDTO;
import com.chainstore.order.dto.AfterSaleCreateReqDTO;
import com.chainstore.order.dto.AfterSaleCreateRspDTO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.AfterSaleApplyService;
import com.chainstore.order.service.AfterSaleRefundSettlementService;
import com.chainstore.order.service.ZeroRefundSettlementService;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

class AfterSaleSubmitServiceImplTest {

    private static final long MERCHANT_ID = 7L;
    private static final long CUSTOMER_ID = 9L;
    private static final long LOCATION_ID = 82L;
    private static final long PAY_ID = 10L;
    private static final long SHOP_ID = 11L;
    private static final long ITEM_ID = 12L;
    private static final long SALE_ID = 200L;
    private static final String SALE_NO = "AS202612190001";
    private static final String REFUND_NO = "RF202612190001";

    private final MerchantApi merchants = mock();
    private final AfterSaleApplyService applyService = mock();
    private final OrderMapper orders = mock();
    private final ZeroRefundSettlementService zeroRefundSettlement = mock();
    private final AfterSaleRefundSettlementService refundSettlement = mock();
    private final ObjectProvider<AfterSaleRefundSettlementService> refundSettlementProvider = mock();
    private final AfterSaleRefundGateway refundGateway = mock();
    private final RecordingTxManager txManager = new RecordingTxManager();

    private final AfterSaleSubmitServiceImpl service = new AfterSaleSubmitServiceImpl(
            merchants, applyService, orders, zeroRefundSettlement, refundSettlementProvider, refundGateway, txManager);

    @BeforeEach
    void setUp() {
        MerchantInfo merchant = mock();
        when(merchant.id()).thenReturn(MERCHANT_ID);
        when(merchants.requireOpenShop("shop")).thenReturn(merchant);
        when(refundSettlementProvider.getObject()).thenReturn(refundSettlement);
    }

    @Test
    void returnRefundCommitsPendingReviewWithoutTouchingGatewayOrSettlement() {
        var req = request("RETURN_REFUND", "  商品破损  ", "  外包装变形  ");
        var app = new AfterSaleApplicationBO(SALE_ID, SALE_NO, PAY_ID, AfterSaleStatus.PENDING_REVIEW, 3300L, 5, false);
        when(applyService.apply(SHOP_ID, CUSTOMER_ID, AfterSaleType.RETURN_REFUND,
                List.of(new AfterSaleSelectionBO(ITEM_ID, 2)), "商品破损", "外包装变形"))
                .thenAnswer(inv -> {
                    assertThat(MerchantContext.require()).isEqualTo(MERCHANT_ID);
                    assertThat(txManager.inTransaction).isTrue();
                    return app;
                });

        AfterSaleCreateRspDTO rsp = service.submit("shop", CUSTOMER_ID, req);

        assertThat(rsp).isEqualTo(AfterSaleCreateRspDTO.builder()
                .id(SALE_ID)
                .afterSaleNo(SALE_NO)
                .type(AfterSaleType.RETURN_REFUND)
                .status(AfterSaleStatus.PENDING_REVIEW)
                .refundAmount(3300L)
                .refundPoints(5)
                .build());
        assertThat(txManager.committed).isOne();
        assertThat(txManager.rolledBack).isZero();
        assertThat(txManager.lastIsolation).isEqualTo(TransactionDefinition.ISOLATION_READ_COMMITTED);
        assertThat(txManager.lastReadOnly).isFalse();
        assertThat(MerchantContext.get()).isNull();
        verifyNoInteractions(orders, zeroRefundSettlement, refundSettlement, refundGateway);
    }

    @Test
    void positiveRefundOnlyRegistersInTxExecutesAfterCommitAndReturnsRefundedOnSuccess() {
        var req = request("REFUND_ONLY", "  不想要了  ", "   ");
        var app = new AfterSaleApplicationBO(SALE_ID, SALE_NO, PAY_ID, AfterSaleStatus.REFUNDING, 3300L, 5, true);
        when(applyService.apply(SHOP_ID, CUSTOMER_ID, AfterSaleType.REFUND_ONLY,
                List.of(new AfterSaleSelectionBO(ITEM_ID, 2)), "不想要了", null))
                .thenAnswer(inv -> {
                    assertThat(txManager.inTransaction).isTrue();
                    return app;
                });
        when(refundGateway.register(PAY_ID, SALE_ID, 3300L)).thenAnswer(inv -> {
            assertThat(MerchantContext.require()).isEqualTo(MERCHANT_ID);
            assertThat(txManager.inTransaction).isTrue();
            return REFUND_NO;
        });
        when(refundGateway.execute(REFUND_NO, PAY_ID, SALE_ID, 3300L)).thenAnswer(inv -> {
            assertThat(MerchantContext.require()).isEqualTo(MERCHANT_ID);
            assertThat(txManager.inTransaction).isFalse();
            assertThat(txManager.committed).isOne();
            return AfterSaleRefundChannelStatus.SUCCESS;
        });

        AfterSaleCreateRspDTO rsp = service.submit("shop", CUSTOMER_ID, req);

        assertThat(rsp.getStatus()).isEqualTo(AfterSaleStatus.REFUNDED);
        assertThat(rsp.getRefundAmount()).isEqualTo(3300L);
        assertThat(rsp.getRefundPoints()).isEqualTo(5);
        assertThat(txManager.committed).isOne();
        assertThat(txManager.rolledBack).isZero();
        verify(refundGateway).register(PAY_ID, SALE_ID, 3300L);
        verify(refundGateway).execute(REFUND_NO, PAY_ID, SALE_ID, 3300L);
        verifyNoInteractions(orders, zeroRefundSettlement, refundSettlement);
    }

    @Test
    void positiveRefundOnlyKeepsRefundingWhenExecuteReturnsProcessingOrThrows() {
        var req = request("REFUND_ONLY", "退款", null);
        var app = new AfterSaleApplicationBO(SALE_ID, SALE_NO, PAY_ID, AfterSaleStatus.REFUNDING, 3300L, 0, true);
        when(applyService.apply(SHOP_ID, CUSTOMER_ID, AfterSaleType.REFUND_ONLY,
                List.of(new AfterSaleSelectionBO(ITEM_ID, 2)), "退款", null)).thenReturn(app);
        when(refundGateway.register(PAY_ID, SALE_ID, 3300L)).thenReturn(REFUND_NO);
        when(refundGateway.execute(REFUND_NO, PAY_ID, SALE_ID, 3300L))
                .thenReturn(AfterSaleRefundChannelStatus.PROCESSING)
                .thenThrow(new IllegalStateException("network timeout"));

        assertThat(service.submit("shop", CUSTOMER_ID, req).getStatus()).isEqualTo(AfterSaleStatus.REFUNDING);
        assertThat(service.submit("shop", CUSTOMER_ID, req).getStatus()).isEqualTo(AfterSaleStatus.REFUNDING);
        assertThat(txManager.committed).isEqualTo(2);
        assertThat(txManager.rolledBack).isZero();
    }

    @Test
    void registerFailureRollsBackStepOneAndNeverCallsExecute() {
        var req = request("REFUND_ONLY", "退款", null);
        var app = new AfterSaleApplicationBO(SALE_ID, SALE_NO, PAY_ID, AfterSaleStatus.REFUNDING, 3300L, 0, true);
        var failure = new BizException(ORDER_STATUS_CONFLICT);
        when(applyService.apply(SHOP_ID, CUSTOMER_ID, AfterSaleType.REFUND_ONLY,
                List.of(new AfterSaleSelectionBO(ITEM_ID, 2)), "退款", null)).thenReturn(app);
        when(refundGateway.register(PAY_ID, SALE_ID, 3300L)).thenThrow(failure);

        assertThatThrownBy(() -> service.submit("shop", CUSTOMER_ID, req)).isSameAs(failure);
        assertThat(txManager.committed).isZero();
        assertThat(txManager.rolledBack).isOne();
        verify(refundGateway, never()).execute(any(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void zeroCashOnZeroPayOrderSettlesViaZeroRefundSettlementInSameTx() {
        var req = request("REFUND_ONLY", "零元退", null);
        var app = new AfterSaleApplicationBO(SALE_ID, SALE_NO, PAY_ID, AfterSaleStatus.REFUNDING, 0L, 10, true);
        when(applyService.apply(SHOP_ID, CUSTOMER_ID, AfterSaleType.REFUND_ONLY,
                List.of(new AfterSaleSelectionBO(ITEM_ID, 2)), "零元退", null)).thenReturn(app);
        when(orders.selectShopOrderByIdOnly(SHOP_ID)).thenReturn(shopOrder(0L));
        when(orders.selectPayOrderById(PAY_ID)).thenReturn(payOrder(0L));
        when(zeroRefundSettlement.settleApplication(SHOP_ID, LOCATION_ID, CUSTOMER_ID, app)).thenAnswer(inv -> {
            assertThat(txManager.inTransaction).isTrue();
            return true;
        });

        AfterSaleCreateRspDTO rsp = service.submit("shop", CUSTOMER_ID, req);

        assertThat(rsp.getStatus()).isEqualTo(AfterSaleStatus.REFUNDED);
        assertThat(rsp.getRefundAmount()).isZero();
        assertThat(rsp.getRefundPoints()).isEqualTo(10);
        assertThat(txManager.committed).isOne();
        verify(zeroRefundSettlement).settleApplication(SHOP_ID, LOCATION_ID, CUSTOMER_ID, app);
        verifyNoInteractions(refundSettlement, refundGateway);
    }

    @Test
    void zeroCashLineOnPositivePayOrderSettlesViaAfterSaleRefundSettlementInSameTx() {
        var req = request("REFUND_ONLY", "零现金行退", null);
        var app = new AfterSaleApplicationBO(SALE_ID, SALE_NO, PAY_ID, AfterSaleStatus.REFUNDING, 0L, 4, true);
        when(applyService.apply(SHOP_ID, CUSTOMER_ID, AfterSaleType.REFUND_ONLY,
                List.of(new AfterSaleSelectionBO(ITEM_ID, 2)), "零现金行退", null)).thenReturn(app);
        when(orders.selectShopOrderByIdOnly(SHOP_ID)).thenReturn(shopOrder(1000L));
        when(orders.selectPayOrderById(PAY_ID)).thenReturn(payOrder(1000L));
        when(refundSettlement.settleZeroCashRefund(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID)).thenAnswer(inv -> {
            assertThat(txManager.inTransaction).isTrue();
            return true;
        });

        AfterSaleCreateRspDTO rsp = service.submit("shop", CUSTOMER_ID, req);

        assertThat(rsp.getStatus()).isEqualTo(AfterSaleStatus.REFUNDED);
        assertThat(rsp.getRefundAmount()).isZero();
        assertThat(rsp.getRefundPoints()).isEqualTo(4);
        assertThat(txManager.committed).isOne();
        verify(refundSettlement).settleZeroCashRefund(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID);
        verifyNoInteractions(zeroRefundSettlement, refundGateway);
    }

    private static AfterSaleCreateReqDTO request(String type, String reason, String description) {
        var item = new AfterSaleCreateItemReqDTO();
        item.setItemOrderId(ITEM_ID);
        item.setQuantity(2);
        var req = new AfterSaleCreateReqDTO();
        req.setShopOrderId(SHOP_ID);
        req.setType(type);
        req.setItems(List.of(item));
        req.setReason(reason);
        req.setDescription(description);
        return req;
    }

    private static Order shopOrder(long payAmount) {
        var shop = new Order();
        shop.setId(SHOP_ID);
        shop.setPayOrderId(PAY_ID);
        shop.setLocationId(LOCATION_ID);
        shop.setCustomerId(CUSTOMER_ID);
        shop.setPayAmount(payAmount);
        return shop;
    }

    private static Order payOrder(long payAmount) {
        var pay = new Order();
        pay.setId(PAY_ID);
        pay.setPayAmount(payAmount);
        return pay;
    }

    private static final class RecordingTxManager implements PlatformTransactionManager {
        boolean inTransaction;
        int committed;
        int rolledBack;
        int lastIsolation;
        boolean lastReadOnly;

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            this.inTransaction = true;
            this.lastIsolation = definition.getIsolationLevel();
            this.lastReadOnly = definition.isReadOnly();
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {
            this.inTransaction = false;
            this.committed++;
        }

        @Override
        public void rollback(TransactionStatus status) {
            this.inTransaction = false;
            this.rolledBack++;
        }
    }
}
