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
import com.chainstore.order.api.AfterSaleRefundGateway;
import com.chainstore.order.api.dto.AfterSaleRefundChannelStatus;
import com.chainstore.order.bo.AfterSaleReceiptBO;
import com.chainstore.order.mapper.AfterSaleReceiptMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.AfterSaleReceiptService;
import com.chainstore.order.service.AfterSaleRefundSettlementService;
import com.chainstore.order.service.ZeroRefundSettlementService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

class AfterSaleConfirmReceiptServiceImplTest {

    private static final long PAY_ID = 10L;
    private static final long SHOP_ID = 11L;
    private static final long LOCATION_ID = 82L;
    private static final long CUSTOMER_ID = 71L;
    private static final long SALE_ID = 200L;
    private static final String REFUND_NO = "RF202612190009";

    private final AfterSaleReceiptService receiptService = mock();
    private final AfterSaleReceiptMapper receiptMapper = mock();
    private final OrderMapper orders = mock();
    private final ZeroRefundSettlementService zeroRefundSettlement = mock();
    private final AfterSaleRefundSettlementService refundSettlement = mock();
    private final ObjectProvider<AfterSaleRefundSettlementService> refundSettlementProvider = mock();
    private final AfterSaleRefundGateway refundGateway = mock();
    private final RecordingTxManager txManager = new RecordingTxManager();

    private final AfterSaleConfirmReceiptServiceImpl service = new AfterSaleConfirmReceiptServiceImpl(
            receiptService, receiptMapper, orders, zeroRefundSettlement, refundSettlementProvider,
            refundGateway, txManager);

    @BeforeEach
    void setUp() {
        when(refundSettlementProvider.getObject()).thenReturn(refundSettlement);
    }

    @Test
    void positiveRefundRegistersInReadCommittedTxAndExecutesOutsideTx() {
        var receipt = new AfterSaleReceiptBO(PAY_ID, SALE_ID, 120L, true);
        when(receiptService.confirmReceipt(SALE_ID)).thenAnswer(inv -> {
            assertThat(txManager.inTransaction).isTrue();
            return receipt;
        });
        when(refundGateway.register(PAY_ID, SALE_ID, 120L)).thenAnswer(inv -> {
            assertThat(txManager.inTransaction).isTrue();
            return REFUND_NO;
        });
        when(refundGateway.execute(REFUND_NO, PAY_ID, SALE_ID, 120L)).thenAnswer(inv -> {
            assertThat(txManager.inTransaction).isFalse();
            assertThat(txManager.committed).isOne();
            return AfterSaleRefundChannelStatus.SUCCESS;
        });

        service.confirmReceipt(SALE_ID);

        assertThat(txManager.committed).isOne();
        assertThat(txManager.rolledBack).isZero();
        assertThat(txManager.lastIsolation).isEqualTo(TransactionDefinition.ISOLATION_READ_COMMITTED);
        assertThat(txManager.lastReadOnly).isFalse();
        verify(refundGateway).register(PAY_ID, SALE_ID, 120L);
        verify(refundGateway).execute(REFUND_NO, PAY_ID, SALE_ID, 120L);
        verifyNoInteractions(receiptMapper, orders, zeroRefundSettlement, refundSettlement);
    }

    @Test
    void swallowsTransientExecuteFailureWithoutRollingBackCommittedReceipt() {
        var receipt = new AfterSaleReceiptBO(PAY_ID, SALE_ID, 120L, true);
        when(receiptService.confirmReceipt(SALE_ID)).thenReturn(receipt);
        when(refundGateway.register(PAY_ID, SALE_ID, 120L)).thenReturn(REFUND_NO);
        when(refundGateway.execute(REFUND_NO, PAY_ID, SALE_ID, 120L))
                .thenThrow(new IllegalStateException("channel timeout"));

        service.confirmReceipt(SALE_ID);

        assertThat(txManager.committed).isOne();
        assertThat(txManager.rolledBack).isZero();
        verify(refundGateway).execute(REFUND_NO, PAY_ID, SALE_ID, 120L);
    }

    @Test
    void registerFailureRollsBackStepOneAndSkipsExecute() {
        var receipt = new AfterSaleReceiptBO(PAY_ID, SALE_ID, 120L, true);
        var failure = new BizException(ORDER_STATUS_CONFLICT);
        when(receiptService.confirmReceipt(SALE_ID)).thenReturn(receipt);
        when(refundGateway.register(PAY_ID, SALE_ID, 120L)).thenThrow(failure);

        assertThatThrownBy(() -> service.confirmReceipt(SALE_ID)).isSameAs(failure);
        assertThat(txManager.committed).isZero();
        assertThat(txManager.rolledBack).isOne();
        verify(refundGateway, never()).execute(any(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void replayWithInitiateRefundFalseSkipsSettlementAndGateway() {
        when(receiptService.confirmReceipt(SALE_ID))
                .thenReturn(new AfterSaleReceiptBO(PAY_ID, SALE_ID, 120L, false));

        service.confirmReceipt(SALE_ID);

        assertThat(txManager.committed).isOne();
        verifyNoInteractions(receiptMapper, orders, zeroRefundSettlement, refundSettlement, refundGateway);
    }

    @Test
    void zeroCashOnZeroPayOrderSettlesViaZeroRefundSettlementInSameTx() {
        var receipt = new AfterSaleReceiptBO(PAY_ID, SALE_ID, 0L, true);
        var located = new Order();
        located.setId(SHOP_ID);
        when(receiptService.confirmReceipt(SALE_ID)).thenReturn(receipt);
        when(receiptMapper.findShop(SALE_ID)).thenReturn(located);
        when(orders.selectShopOrderByIdOnly(SHOP_ID)).thenReturn(shopOrder(0L));
        when(orders.selectPayOrderById(PAY_ID)).thenReturn(payOrder(0L));
        when(zeroRefundSettlement.settleReceipt(SHOP_ID, LOCATION_ID, CUSTOMER_ID, receipt)).thenAnswer(inv -> {
            assertThat(txManager.inTransaction).isTrue();
            return true;
        });

        service.confirmReceipt(SALE_ID);

        assertThat(txManager.committed).isOne();
        verify(zeroRefundSettlement).settleReceipt(SHOP_ID, LOCATION_ID, CUSTOMER_ID, receipt);
        verifyNoInteractions(refundSettlement, refundGateway);
    }

    @Test
    void zeroCashLineOnPositivePayOrderSettlesViaAfterSaleRefundSettlementInSameTx() {
        var receipt = new AfterSaleReceiptBO(PAY_ID, SALE_ID, 0L, true);
        var located = new Order();
        located.setId(SHOP_ID);
        when(receiptService.confirmReceipt(SALE_ID)).thenReturn(receipt);
        when(receiptMapper.findShop(SALE_ID)).thenReturn(located);
        when(orders.selectShopOrderByIdOnly(SHOP_ID)).thenReturn(shopOrder(1000L));
        when(orders.selectPayOrderById(PAY_ID)).thenReturn(payOrder(1000L));
        when(refundSettlement.settleZeroCashRefund(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID)).thenAnswer(inv -> {
            assertThat(txManager.inTransaction).isTrue();
            return true;
        });

        service.confirmReceipt(SALE_ID);

        assertThat(txManager.committed).isOne();
        verify(refundSettlement).settleZeroCashRefund(SHOP_ID, LOCATION_ID, CUSTOMER_ID, SALE_ID);
        verifyNoInteractions(zeroRefundSettlement, refundGateway);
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
