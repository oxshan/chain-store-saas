package com.chainstore.app.order;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDING;
import static com.chainstore.order.enums.AfterSaleType.REFUND_ONLY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.bo.AfterSaleApplicationBO;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.service.AfterSaleApplyService;
import com.chainstore.payment.api.PayScene;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.api.RefundQuotaApi;
import com.chainstore.payment.api.dto.RefundQuotaDTO;
import com.chainstore.payment.enums.PaymentChannelType;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.service.AfterSaleRefundService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

class AfterSaleApplyRefundIntegrationTest extends IntegrationTest {

    private static final long CUSTOMER = 71;
    private static final long LOCATION = 82;

    @Autowired AfterSaleApplyService applications;
    @Autowired OrderOperateLogMapper logs;
    @Autowired AfterSaleMapper sales;
    @Autowired AfterSaleItemMapper lines;
    @Autowired OrderMapper orders;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired AfterSaleRefundService registration;
    @Autowired RefundQuotaApi quotas;
    @Autowired PayPaymentMapper payments;
    @Autowired PayRefundMapper refunds;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcClient jdbc;

    private TransactionTemplate caller;
    private long merchant;
    private long shop;
    private long pay;
    private long item;
    private long free;

    @BeforeEach
    void prepare() {
        caller = new TransactionTemplate(transactions.getTransactionManager());
        caller.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        caller.setTimeout(10);
        merchant = ids.nextId();
        pay = ids.nextId();
        shop = ids.nextId();
        item = ids.nextId();
        free = ids.nextId();
        order(pay, "PAY", null, null, 4, 109, 12, 9);
        order(shop, "SHOP", pay, pay, 4, 109, 12, 9);
        order(item, "ITEM", shop, pay, 3, 100, 8, 0);
        order(free, "ITEM", shop, pay, 1, 0, 4, 0);
    }

    @Test
    void commitsApplicationAndReservesOnlyItsCashShareOnce() {
        MerchantContext.runAs(merchant, () -> {
            var paid = payment();
            String number = caller.execute(tx -> {
                var result = apply();
                String first = register(result);
                assertThat(register(result)).isEqualTo(first);
                return first;
            });
            assertCommitted(paid, number);
        });
    }

    @Test
    void outerFailureAfterRegistrationRestoresBothSidesForRetry() {
        MerchantContext.runAs(merchant, () -> {
            var paid = payment();
            assertThatThrownBy(() -> caller.executeWithoutResult(tx -> {
                String number = register(apply());
                assertCommitted(paid, number);
                throw new IllegalStateException("登记后中断");
            })).isInstanceOf(IllegalStateException.class).hasMessage("登记后中断");
            assertEmpty();
            assertQuota(paid, 0);
            assertCommitted(paid, submit());
        });
    }

    @Test
    void anotherMerchantsSuccessfulPaymentCannotFundTheApplication() {
        long other = ids.nextId();
        var foreign = MerchantContext.callAs(other, this::payment);
        MerchantContext.runAs(other, () -> assertThatThrownBy(this::submit)
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode()).isEqualTo(ORDER_NOT_FOUND)));
        MerchantContext.runAs(merchant, () -> {
            assertThatThrownBy(this::submit).isInstanceOfSatisfying(BizException.class,
                    e -> assertThat(e.errorCode()).isEqualTo(PaymentErrorCode.PAYMENT_NOT_FOUND));
            assertEmpty();
            assertThat(quotas.findByPayOrderId(pay)).isEmpty();
            var paid = payment();
            String number = submit();
            assertCommitted(paid, number);
            MerchantContext.runAs(other, () -> {
                assertThat(refunds.selectByRefundNo(number)).isNull();
                assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER)).isEmpty();
                assertQuota(foreign, 0);
            });
        });
    }

    private String submit() {
        return caller.execute(tx -> register(apply()));
    }

    private AfterSaleApplicationBO apply() {
        return applications.apply(shop, CUSTOMER, REFUND_ONLY,
                List.of(new AfterSaleSelectionBO(item, 1)), "退款", null);
    }

    private String register(AfterSaleApplicationBO result) {
        assertThat(result.getStatus()).isEqualTo(REFUNDING);
        assertThat(result.isInitiateRefund()).isTrue();
        assertThat(result.getPayOrderId()).isEqualTo(pay);
        assertThat(result.getRefundAmount()).isEqualTo(33);
        return registration.register(result.getPayOrderId(), result.getAfterSaleId(), result.getRefundAmount());
    }

    private void assertCommitted(PayPayment paid, String number) {
        var refund = refunds.selectByRefundNo(number);
        assertThat(refund.getPaymentId()).isEqualTo(paid.getId());
        assertThat(refund.getPayOrderId()).isEqualTo(pay);
        assertThat(refund.getAmount()).isEqualTo(33);
        assertThat(refund.getRefundType()).isEqualTo(RefundType.AFTER_SALE);
        assertThat(refund.getStatus()).isEqualTo(RefundStatus.PROCESSING);
        assertThat(refund.getChannelRefundNo()).isNull();
        assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER)).singleElement().satisfies(sale -> {
            assertThat(sale.getId()).isEqualTo(refund.getAfterSaleId());
            assertThat(sale.getRefundAmount()).isEqualTo(refund.getAmount());
            assertThat(sale.getStatus()).isEqualTo(REFUNDING);
        });
        assertThat(lines.selectByShop(shop, LOCATION, CUSTOMER)).singleElement().satisfies(line -> {
            assertThat(line.getAfterSaleId()).isEqualTo(refund.getAfterSaleId());
            assertThat(line.getItemOrderId()).isEqualTo(item);
            assertThat(line.getQuantity()).isOne();
            assertThat(line.getRefundAmount()).isEqualTo(33);
        });
        assertThat(logs.selectShopLogs(shop, LOCATION)).singleElement().satisfies(log ->
                assertThat(log.getToContent()).contains(refund.getAfterSaleId().toString()));
        assertReverse("IN_PROGRESS");
        assertQuota(paid, 33);
    }

    private void assertEmpty() {
        assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER)).isEmpty();
        assertThat(lines.selectByShop(shop, LOCATION, CUSTOMER)).isEmpty();
        assertThat(logs.selectShopLogs(shop, LOCATION)).isEmpty();
        assertThat(refunds.selectCount(null)).isZero();
        assertReverse("NONE");
    }

    private void assertReverse(String status) {
        assertThat(orders.selectShopOrderById(shop, LOCATION).getReverseStatus()).isEqualTo(status);
        assertThat(orders.selectItemOrderById(item, LOCATION).getReverseStatus()).isEqualTo(status);
    }

    private void assertQuota(PayPayment paid, long pending) {
        assertThat(quotas.findByPayOrderId(pay)).contains(
                new RefundQuotaDTO(pay, paid.getId(), 109L, 0L, pending, 109L - pending));
    }

    private PayPayment payment() {
        var paid = new PayPayment();
        paid.setPayNo("%020d".formatted(ids.nextId()));
        paid.setPayOrderId(pay);
        paid.setChannel(PaymentChannelType.WECHAT_MOCK);
        paid.setScene(PayScene.H5);
        paid.setSubMchid("apply-refund");
        paid.setAmount(109L);
        paid.setPaidAmount(109L);
        paid.setStatus(PaymentStatus.SUCCESS);
        payments.insert(paid);
        return paid;
    }

    private void order(long id, String level, Long parent, Long payId, int quantity, long cash, int points, long freight) {
        jdbc.sql("""
                INSERT INTO ord_order (id, merchant_id, order_no, level, parent_order_id, pay_order_id,
                    customer_id, member_id, location_id, fulfillment_type, quantity, goods_amount,
                    promotion_amount, points_used, points_amount, freight_amount, pay_amount,
                    status, reverse_status, refunded_quantity, refunded_amount, visible, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 90, ?, 'EXPRESS', ?, ?, ?, ?, ?, ?, ?,
                        'PAID', 'NONE', 0, 0, 1, NOW(3), NOW(3))
                """).params(id, merchant, numbers.next(), level, parent, payId, CUSTOMER, LOCATION, quantity,
                cash - freight + 2L * points, points, points, points, freight, cash).update();
    }
}
