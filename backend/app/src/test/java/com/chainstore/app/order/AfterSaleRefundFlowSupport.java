package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.service.AfterSaleApplyService;
import com.chainstore.payment.api.NotificationRequest;
import com.chainstore.payment.api.PayScene;
import com.chainstore.payment.api.RefundQuotaApi;
import com.chainstore.payment.enums.PaymentChannelType;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.service.AfterSaleRefundExecutionService;
import com.chainstore.payment.service.AfterSaleRefundService;
import com.chainstore.payment.service.AfterSaleRefundSuccessService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

abstract class AfterSaleRefundFlowSupport extends IntegrationTest {

    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired PayPaymentMapper payments;
    @Autowired AfterSaleApplyService applications;
    @Autowired AfterSaleRefundService registration;
    @Autowired AfterSaleRefundExecutionService execution;
    @Autowired AfterSaleRefundSuccessService success;
    @Autowired RefundQuotaApi quotas;

    long merchant;
    long pay;
    long shop;
    long firstItem;
    long secondItem;
    String payNo;
    String sub;

    record Request(long sale, String number, long amount) {}

    @BeforeEach
    void prepareOrders() {
        merchant = ids.nextId();
        pay = ids.nextId();
        shop = ids.nextId();
        firstItem = ids.nextId();
        secondItem = ids.nextId();
        payNo = "%020d".formatted(ids.nextId());
        sub = "flow-" + merchant;
        order(pay, "PAY", null, null, 2, 100);
        order(shop, "SHOP", pay, pay, 2, 100);
        order(firstItem, "ITEM", shop, pay, 1, 50);
        order(secondItem, "ITEM", shop, pay, 1, 50);
    }

    private void order(long id, String level, Long parent, Long payId, int quantity, long cash) {
        jdbc.sql("""
                INSERT INTO ord_order (id, merchant_id, order_no, level, parent_order_id, pay_order_id,
                    customer_id, member_id, location_id, fulfillment_type, quantity, goods_amount,
                    promotion_amount, points_used, points_amount, freight_amount, pay_amount,
                    status, reverse_status, refunded_quantity, refunded_amount, visible, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, 71, 90, 82, 'EXPRESS', ?, ?, 0, 0, 0, 0, ?,
                        'PAID', 'NONE', 0, 0, 1, NOW(3), NOW(3))
                """).params(id, merchant, numbers.next(), level, parent, payId, quantity, cash, cash).update();
    }

    void paid(String tradeNo) {
        var payment = new PayPayment();
        payment.setPayNo(payNo);
        payment.setPayOrderId(pay);
        payment.setChannel(PaymentChannelType.WECHAT_MOCK);
        payment.setScene(PayScene.H5);
        payment.setSubMchid(sub);
        payment.setChannelTradeNo(tradeNo);
        payment.setAmount(100L);
        payment.setPaidAmount(100L);
        payment.setStatus(PaymentStatus.SUCCESS);
        MerchantContext.runAs(merchant, () -> payments.insert(payment));
    }

    Request apply(long item) {
        var caller = new TransactionTemplate(transactions);
        caller.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return MerchantContext.callAs(merchant, () -> caller.execute(tx -> {
            var sale = applications.apply(shop, 71, AfterSaleType.REFUND_ONLY,
                    List.of(new AfterSaleSelectionBO(item, 1)), "退款", null);
            assertThat(sale.isInitiateRefund()).isTrue();
            assertThat(sale.getPayOrderId()).isEqualTo(pay);
            assertThat(sale.getRefundAmount()).isEqualTo(50L);
            String number = registration.register(sale.getPayOrderId(), sale.getAfterSaleId(), sale.getRefundAmount());
            return new Request(sale.getAfterSaleId(), number, sale.getRefundAmount());
        }));
    }

    void submit(Request request) {
        MerchantContext.runAs(merchant, () -> assertThat(execution.execute(
                request.number(), pay, request.sale(), request.amount())).isEqualTo(RefundStatus.PROCESSING));
        assertThat(evidence(request)).isEmpty();
    }

    void reconcile(Request request) {
        MerchantContext.runAs(merchant, () -> assertThat(execution.reconcile(
                request.number(), pay, request.sale(), request.amount())).isEqualTo(RefundStatus.SUCCESS));
    }

    Optional<LocalDateTime> evidence(Request request) {
        return MerchantContext.callAs(merchant, () -> success.findRefundedAt(
                request.number(), pay, request.sale(), request.amount()));
    }

    void assertQuota(long refunded, long pending) {
        var quota = MerchantContext.callAs(merchant, () -> quotas.findByPayOrderId(pay).orElseThrow());
        assertThat(quota.getRefundedAmount()).isEqualTo(refunded);
        assertThat(quota.getPendingAmount()).isEqualTo(pending);
    }

    void callback(NotificationRequest request) throws Exception {
        mvc.perform(post("/api/callback/v1/payments/wechat")
                        .header("Wechatpay-Serial", request.serial())
                        .header("Wechatpay-Timestamp", request.timestamp())
                        .header("Wechatpay-Nonce", request.nonce())
                        .header("Wechatpay-Signature", request.signature())
                        .contentType("application/json").content(request.body()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"));
    }
}
