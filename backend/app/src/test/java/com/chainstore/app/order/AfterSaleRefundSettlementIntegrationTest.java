package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.notification.event.SmsNotificationEvent;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.order.api.AfterSaleRefundGateway;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.dto.AfterSaleRefundChannelStatus;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.AfterSaleApplyService;
import com.chainstore.order.service.AfterSaleRefundSettlementService;
import com.chainstore.payment.api.ChannelNotification;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.NotificationRequest;
import com.chainstore.payment.api.PayScene;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.enums.PaymentChannelType;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.model.PayPayment;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@TestPropertySource(properties = {
        "chainstore.payment.wechat.base-url=http://localhost:8091",
        "chainstore.payment.wechat.mock-sub-merchant=true"
})
@Timeout(45)
class AfterSaleRefundSettlementIntegrationTest extends IntegrationTest {

    private static final LocalDateTime REFUNDED_AT = LocalDateTime.of(2026, 12, 19, 10, 30, 0);

    @MockitoBean PaymentChannel channel;

    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired PlatformTransactionManager txManager;
    @Autowired MemberApi members;
    @Autowired PointsApi points;
    @Autowired StockApi stock;
    @Autowired PickupCodeApi codes;
    @Autowired OrderMapper orders;
    @Autowired ItemSnapshotMapper snapshots;
    @Autowired PayPaymentMapper payments;
    @Autowired AfterSaleApplyService applications;
    @Autowired AfterSaleRefundGateway refundGateway;
    @Autowired AfterSaleRefundSettlementService settlement;

    private TransactionTemplate rcTx;
    private final List<Long> createdMerchants = new ArrayList<>();
    private final List<Long> createdCustomers = new ArrayList<>();
    private final List<String> createdNotifyIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        rcTx = new TransactionTemplate(txManager);
        rcTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        rcTx.setTimeout(15);
    }

    @AfterEach
    void cleanUp() {
        for (String notifyId : createdNotifyIds) {
            jdbc.sql("DELETE FROM pay_notify_log WHERE notification_id = ?").param(notifyId).update();
        }
        createdNotifyIds.clear();
        rcTx.executeWithoutResult(tx -> {
            for (long m : createdMerchants) {
                for (String table : List.of("sys_mq_outbox", "ord_order_operate_log", "ord_after_sale_item",
                        "ord_after_sale", "pay_refund", "pay_payment", "ful_shipment_item", "ful_shipment",
                        "ful_pickup_code", "store_pickup_slot_reservation", "store_pickup_slot_booking",
                        "inv_stock_ledger", "inv_sku_stock", "mbr_points_ledger", "mkt_member_coupon",
                        "mbr_member", "ord_order", "ord_item_snapshot")) {
                    jdbc.sql("DELETE FROM " + table + " WHERE merchant_id = ?").param(m).update();
                }
                jdbc.sql("DELETE FROM plat_merchant WHERE id = ?").param(m).update();
            }
            for (long c : createdCustomers) {
                jdbc.sql("DELETE FROM auth_customer WHERE id = ?").param(c).update();
            }
        });
        createdMerchants.clear();
        createdCustomers.clear();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void paymentCallbackSuccessSettlesOrderRightsAuditSmsCloseAndReplaysIdempotently(boolean pickup) throws Exception {
        Fixture f = createFixture(pickup, 1000L, 1, 1000L, 0, 0L, 10, true);
        RegisteredSale reg = applyAndRegister(f, f.firstItem(), 1);
        assertThat(reg.refundAmount()).isEqualTo(1000L);

        // 1. 收到支付回调 SUCCESS：自动触发订单侧全套结算闭环。
        ChannelRefund success = channelRefund(f, reg.refundNo(), 1000L, ChannelRefundStatus.SUCCESS, REFUNDED_AT);
        NotificationRequest notification = notification(success);
        postCallback(notification, 200, "SUCCESS");

        assertFullClosedState(f, reg.afterSaleId(), reg.refundNo(), 1000L, 10, 10, "10.00", REFUNDED_AT);

        // 2. 重复回调与重复查单 100% 幂等：版本号不变、不重复记账或发短信。
        List<Integer> versions = orderVersions(f.merchant());
        postCallback(notification, 200, "SUCCESS");
        MerchantContext.runAs(f.merchant(), () -> {
            assertThat(refundGateway.reconcile(reg.refundNo(), f.pay(), reg.afterSaleId(), 1000L))
                    .isEqualTo(AfterSaleRefundChannelStatus.SUCCESS);
            assertThat(settlement.onRefundSucceeded(f.pay(), reg.afterSaleId(), reg.refundNo(), 1000L)).isFalse();
        });
        assertThat(orderVersions(f.merchant())).isEqualTo(versions);
        assertFullClosedState(f, reg.afterSaleId(), reg.refundNo(), 1000L, 10, 10, "10.00", REFUNDED_AT);
    }

    @Test
    void reconcileSuccessAutomaticallySettlesOrderAndConcurrentReplaysStayIdempotent() throws Exception {
        Fixture f = createFixture(false, 1000L, 1, 1000L, 0, 0L, 10, true);
        RegisteredSale reg = applyAndRegister(f, f.firstItem(), 1);

        // 1. execute 仅渠道受理返回 PROCESSING，绝不提前结算订单。
        when(channel.queryRefund(f.subMchid(), reg.refundNo()))
                .thenThrow(new BizException(PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND))
                .thenReturn(channelRefund(f, reg.refundNo(), 1000L, ChannelRefundStatus.SUCCESS, REFUNDED_AT));
        when(channel.refund(any())).thenReturn(
                channelRefund(f, reg.refundNo(), 1000L, ChannelRefundStatus.PROCESSING, null));

        MerchantContext.runAs(f.merchant(), () -> {
            assertThat(refundGateway.execute(reg.refundNo(), f.pay(), reg.afterSaleId(), 1000L))
                    .isEqualTo(AfterSaleRefundChannelStatus.PROCESSING);
            assertThat(afterSaleStatus(reg.afterSaleId())).isEqualTo(AfterSaleStatus.REFUNDING.name());
            assertThat(smsCount(f.merchant())).isZero();

            // 2. reconcile 查单入账 SUCCESS：自动触发订单侧全套结算。
            assertThat(refundGateway.reconcile(reg.refundNo(), f.pay(), reg.afterSaleId(), 1000L))
                    .isEqualTo(AfterSaleRefundChannelStatus.SUCCESS);
        });
        assertFullClosedState(f, reg.afterSaleId(), reg.refundNo(), 1000L, 10, 10, "10.00", REFUNDED_AT);

        // 3. 并发重放 onRefundSucceeded 均幂等返回 false，不重复记账或发短信。
        List<Integer> versions = orderVersions(f.merchant());
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        Callable<Boolean> task = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return MerchantContext.callAs(f.merchant(),
                    () -> settlement.onRefundSucceeded(f.pay(), reg.afterSaleId(), reg.refundNo(), 1000L));
        };
        try {
            var left = pool.submit(task);
            var right = pool.submit(task);
            assertThat(left.get(15, TimeUnit.SECONDS)).isFalse();
            assertThat(right.get(15, TimeUnit.SECONDS)).isFalse();
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(orderVersions(f.merchant())).isEqualTo(versions);
        assertThat(smsCount(f.merchant())).isOne();
    }

    @Test
    void rejectsUnbookedPaymentAmountTamperingWrongRefundNoAndCrossMerchant() {
        Fixture f = createFixture(false, 1000L, 1, 1000L, 0, 0L, 10, true);
        RegisteredSale reg = applyAndRegister(f, f.firstItem(), 1);
        long otherMerchant = ids.nextId();
        createdMerchants.add(otherMerchant);
        ensureMerchant(otherMerchant);

        // 1. 跨商户调用：一律 ORDER_NOT_FOUND。
        MerchantContext.runAs(otherMerchant, () -> reject(OrderErrorCode.ORDER_NOT_FOUND,
                () -> settlement.onRefundSucceeded(f.pay(), reg.afterSaleId(), reg.refundNo(), 1000L)));

        // 2. 支付尚未入账 SUCCESS、金额篡改、退款单号不匹配、PAY ID 不匹配：一律 ORDER_STATUS_CONFLICT。
        MerchantContext.runAs(f.merchant(), () -> {
            reject(OrderErrorCode.ORDER_STATUS_CONFLICT,
                    () -> settlement.onRefundSucceeded(f.pay(), reg.afterSaleId(), reg.refundNo(), 1000L));
            reject(OrderErrorCode.ORDER_STATUS_CONFLICT,
                    () -> settlement.onRefundSucceeded(f.pay(), reg.afterSaleId(), reg.refundNo(), 999L));
            reject(OrderErrorCode.ORDER_STATUS_CONFLICT,
                    () -> settlement.onRefundSucceeded(f.pay(), reg.afterSaleId(), "WRONG-NO", 1000L));
            reject(OrderErrorCode.ORDER_STATUS_CONFLICT,
                    () -> settlement.onRefundSucceeded(ids.nextId(), reg.afterSaleId(), reg.refundNo(), 1000L));
        });

        assertThat(afterSaleStatus(reg.afterSaleId())).isEqualTo(AfterSaleStatus.REFUNDING.name());
        assertThat(smsCount(f.merchant())).isZero();
        assertThat(auditCount(f.shop(), "REFUND_SUCCESS")).isZero();
    }

    @Test
    void sideEffectFailureRollsBackOrderSettlementAndAllowsCallbackOrReconcileRetry() throws Exception {
        Fixture f = createFixture(true, 1000L, 1, 1000L, 0, 0L, 10, true);
        RegisteredSale reg = applyAndRegister(f, f.firstItem(), 1);

        // 刻意破坏优惠券绑定的 shop_order_id，触发 RefundCouponService 异常回滚。
        jdbc.sql("UPDATE mkt_member_coupon SET shop_order_id = ? WHERE id = ?")
                .params(ids.nextId(), f.coupon()).update();

        ChannelRefund success = channelRefund(f, reg.refundNo(), 1000L, ChannelRefundStatus.SUCCESS, REFUNDED_AT);
        NotificationRequest firstNotice = notification(success);
        // 首次回调：支付侧已提交 SUCCESS，但订单侧因返券失败整体回滚，回调返回 500 触发渠道重试。
        postCallback(firstNotice, 500, "FAIL");

        assertThat(afterSaleStatus(reg.afterSaleId())).isEqualTo(AfterSaleStatus.REFUNDING.name());
        assertThat(MerchantContext.callAs(f.merchant(),
                () -> stock.available(f.warehouse(), List.of(f.firstSku())))).containsEntry(f.firstSku(), 9);
        assertThat(memberPointsBalance(f.member())).isEqualTo(10);
        assertThat(ledgerCount(f.member(), "USE_RETURN")).isZero();
        assertThat(ledgerCount(f.member(), "EARN_REVOKE")).isZero();
        assertThat(smsCount(f.merchant())).isZero();
        assertThat(auditCount(f.shop(), "REFUND_SUCCESS")).isZero();
        assertThat(MerchantContext.callAs(f.merchant(),
                () -> codes.findByShopOrderId(f.shop()).orElseThrow().getStatus())).isEqualTo(PickupCodeStatus.UNUSED);

        // 修复优惠券后，用重试回调补齐订单侧闭环。
        jdbc.sql("UPDATE mkt_member_coupon SET shop_order_id = ? WHERE id = ?")
                .params(f.shop(), f.coupon()).update();
        NotificationRequest retryNotice = notification(success);
        postCallback(retryNotice, 200, "SUCCESS");

        assertThat(jdbc.sql("SELECT process_result FROM pay_notify_log WHERE notification_id = ?")
                .param(retryNotice.signature()).query(String.class).single()).isEqualTo("PROCESSED");
        assertFullClosedState(f, reg.afterSaleId(), reg.refundNo(), 1000L, 10, 10, "10.00", REFUNDED_AT);

        // 同样验证 reconcile 路径副作用失败回滚后，通过再次 reconcile 补齐闭环。
        Fixture f2 = createFixture(false, 1000L, 1, 1000L, 0, 0L, 10, true);
        RegisteredSale reg2 = applyAndRegister(f2, f2.firstItem(), 1);
        jdbc.sql("UPDATE mkt_member_coupon SET shop_order_id = ? WHERE id = ?")
                .params(ids.nextId(), f2.coupon()).update();
        when(channel.queryRefund(f2.subMchid(), reg2.refundNo()))
                .thenReturn(channelRefund(f2, reg2.refundNo(), 1000L, ChannelRefundStatus.SUCCESS, REFUNDED_AT));
        MerchantContext.runAs(f2.merchant(), () -> assertThatThrownBy(
                () -> refundGateway.reconcile(reg2.refundNo(), f2.pay(), reg2.afterSaleId(), 1000L))
                .isInstanceOf(BizException.class));
        assertThat(afterSaleStatus(reg2.afterSaleId())).isEqualTo(AfterSaleStatus.REFUNDING.name());
        assertThat(smsCount(f2.merchant())).isZero();

        jdbc.sql("UPDATE mkt_member_coupon SET shop_order_id = ? WHERE id = ?")
                .params(f2.shop(), f2.coupon()).update();
        MerchantContext.runAs(f2.merchant(), () ->
                assertThat(refundGateway.reconcile(reg2.refundNo(), f2.pay(), reg2.afterSaleId(), 1000L))
                        .isEqualTo(AfterSaleRefundChannelStatus.SUCCESS));
        assertFullClosedState(f2, reg2.afterSaleId(), reg2.refundNo(), 1000L, 10, 10, "10.00", REFUNDED_AT);
    }

    @Test
    void zeroCashLineOnPositivePayRequiresOriginalEarnedPointsAndSkipsPaymentAndCashSms() {
        // 正实付订单（payAmount = 1000）：item1 占 1000 分现金，item2 为 0 现金 + 10 抵扣积分。
        Fixture f = createFixture(false, 1000L, 1, 1000L, 1, 0L, 10, false);

        long zeroSaleId = MerchantContext.callAs(f.merchant(), () -> rcTx.execute(tx -> {
            var applied = applications.apply(f.shop(), f.customer(), AfterSaleType.REFUND_ONLY,
                    List.of(new AfterSaleSelectionBO(f.secondItem(), 1)), "零现金行退款", null);
            assertThat(applied.getRefundAmount()).isZero();
            assertThat(applied.getRefundPoints()).isEqualTo(10);
            return applied.getAfterSaleId();
        }));

        // 1. 缺少 Mandatory 事务 / 非 READ_COMMITTED / 跨商户校验。
        MerchantContext.runAs(f.merchant(), () -> assertThatThrownBy(
                () -> settlement.settleZeroCashRefund(f.shop(), f.warehouse(), f.customer(), zeroSaleId))
                .isInstanceOf(IllegalTransactionStateException.class));
        long otherMerchant = ids.nextId();
        createdMerchants.add(otherMerchant);
        ensureMerchant(otherMerchant);
        MerchantContext.runAs(otherMerchant, () -> reject(OrderErrorCode.ORDER_NOT_FOUND, () ->
                rcTx.execute(tx -> settlement.settleZeroCashRefund(f.shop(), f.warehouse(), f.customer(), zeroSaleId))));

        // 2. 缺少原支付赠分记录时必须拒绝并整体回滚。
        MerchantContext.runAs(f.merchant(), () -> reject(OrderErrorCode.ORDER_STATUS_CONFLICT, () ->
                rcTx.execute(tx -> settlement.settleZeroCashRefund(f.shop(), f.warehouse(), f.customer(), zeroSaleId))));
        assertThat(afterSaleStatus(zeroSaleId)).isEqualTo(AfterSaleStatus.REFUNDING.name());
        assertThat(ledgerCount(f.member(), "USE_RETURN")).isZero();
        assertThat(auditCount(f.shop(), "REFUND_SUCCESS")).isZero();

        // 3. 补齐原支付赠分后，0 现金售后行结算成功，不扣赠分、不走支付渠道、不发原路退回短信。
        MerchantContext.runAs(f.merchant(), () -> assertThat(points.earn(f.member(), 1000L, f.payOrderNo())
                .getChangePoints()).isEqualTo(10));
        boolean first = MerchantContext.callAs(f.merchant(), () ->
                rcTx.execute(tx -> settlement.settleZeroCashRefund(f.shop(), f.warehouse(), f.customer(), zeroSaleId)));
        assertThat(first).isTrue();

        // 4. 重放幂等返回 false。
        boolean replay = MerchantContext.callAs(f.merchant(), () ->
                rcTx.execute(tx -> settlement.settleZeroCashRefund(f.shop(), f.warehouse(), f.customer(), zeroSaleId)));
        assertThat(replay).isFalse();

        assertThat(afterSaleStatus(zeroSaleId)).isEqualTo(AfterSaleStatus.REFUNDED.name());
        assertThat(MerchantContext.callAs(f.merchant(),
                () -> stock.available(f.warehouse(), List.of(f.secondSku())))).containsEntry(f.secondSku(), 10);
        // 原赠分 10 + 返还抵扣积分 10 = 20，未产生任何 EARN_REVOKE 流水。
        assertThat(memberPointsBalance(f.member())).isEqualTo(20);
        assertThat(ledgerCount(f.member(), "USE_RETURN")).isOne();
        assertThat(ledgerCount(f.member(), "EARN_REVOKE")).isZero();
        assertThat(smsCount(f.merchant())).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE merchant_id = ?")
                .param(f.merchant()).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("""
                SELECT COUNT(*) FROM ord_order_operate_log WHERE order_id = ? AND operate_type = 'REFUND_SUCCESS'
                AND operator_type = 'SYSTEM' AND to_content->>'$.status' = 'REFUNDED'
                AND to_content->>'$.refundAmount' = '0'
                """).param(f.shop()).query(Integer.class).single()).isOne();
        // 第一项仍未退，订单保持 PAID + PARTIAL_REFUNDED。
        Order shop = MerchantContext.callAs(f.merchant(), () -> orders.selectShopOrderByIdOnly(f.shop()));
        assertThat(shop.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(shop.getReverseStatus()).isEqualTo("PARTIAL_REFUNDED");
    }

    private RegisteredSale applyAndRegister(Fixture f, long itemId, int qty) {
        return MerchantContext.callAs(f.merchant(), () -> rcTx.execute(tx -> {
            var applied = applications.apply(f.shop(), f.customer(), AfterSaleType.REFUND_ONLY,
                    List.of(new AfterSaleSelectionBO(itemId, qty)), "退款结算测试", null);
            assertThat(applied.isInitiateRefund()).isTrue();
            String refundNo = refundGateway.register(applied.getPayOrderId(), applied.getAfterSaleId(),
                    applied.getRefundAmount());
            return new RegisteredSale(applied.getAfterSaleId(), refundNo, applied.getRefundAmount());
        }));
    }

    private void assertFullClosedState(Fixture f, long afterSaleId, String refundNo, long refundAmount,
                                       int expectedUsedPointsReturn, int expectedEarnedRevoke,
                                       String smsAmount, LocalDateTime refundedAt) {
        assertThat(afterSaleStatus(afterSaleId)).isEqualTo(AfterSaleStatus.REFUNDED.name());
        assertThat(jdbc.sql("SELECT refunded_at FROM ord_after_sale WHERE id = ?")
                .param(afterSaleId).query(LocalDateTime.class).single()).isEqualTo(refundedAt);
        MerchantContext.runAs(f.merchant(), () -> {
            assertThat(orders.selectPayOrderById(f.pay()).getStatus()).isEqualTo(OrderStatus.CLOSED);
            assertThat(orders.selectShopOrderByIdOnly(f.shop()).getStatus()).isEqualTo(OrderStatus.CLOSED);
            assertThat(orders.selectShopOrderByIdOnly(f.shop()).getReverseStatus()).isEqualTo("REFUNDED");
            assertThat(orders.selectItemOrderById(f.firstItem(), f.warehouse()).getStatus())
                    .isEqualTo(OrderStatus.CLOSED);
            assertThat(stock.available(f.warehouse(), List.of(f.firstSku()))).containsEntry(f.firstSku(), 10);
        });
        assertThat(jdbc.sql("SELECT COUNT(*) FROM inv_stock_ledger WHERE merchant_id = ? AND biz_type = 'REFUND_RETURN'")
                .param(f.merchant()).query(Integer.class).single()).isOne();
        assertThat(ledgerCount(f.member(), "USE_RETURN")).isEqualTo(expectedUsedPointsReturn > 0 ? 1 : 0);
        assertThat(ledgerCount(f.member(), "EARN_REVOKE")).isEqualTo(expectedEarnedRevoke > 0 ? 1 : 0);
        // 原赠分 10 - 扣回 10 + 返还抵扣 10 = 10。
        assertThat(memberPointsBalance(f.member())).isEqualTo(expectedUsedPointsReturn);

        var voucher = jdbc.sql("SELECT status, shop_order_id FROM mkt_member_coupon WHERE id = ?")
                .param(f.coupon()).query().singleRow();
        assertThat(voucher.get("status")).isEqualTo("UNUSED");
        assertThat(voucher.get("shop_order_id")).isNull();

        if (f.pickup()) {
            assertThat(MerchantContext.callAs(f.merchant(),
                    () -> codes.findByShopOrderId(f.shop()).orElseThrow().getStatus()))
                    .isEqualTo(PickupCodeStatus.VOID);
            assertThat(jdbc.sql("SELECT status FROM store_pickup_slot_reservation WHERE merchant_id = ?")
                    .param(f.merchant()).query(String.class).single()).isEqualTo("RELEASED");
            assertThat(jdbc.sql("SELECT booked FROM store_pickup_slot_booking WHERE merchant_id = ?")
                    .param(f.merchant()).query(Integer.class).single()).isOne();
        }

        assertThat(smsCount(f.merchant())).isOne();
        String key = "refund-succeeded:" + f.merchant() + ":" + afterSaleId;
        String payload = jdbc.sql("""
                SELECT payload FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ? AND msg_key = ?
                """).params(f.merchant(), SmsNotificationEvent.TOPIC, key).query(String.class).single();
        var smsEvent = json.readValue(payload, SmsNotificationEvent.class);
        assertThat(smsEvent.getReceiverPhone()).isEqualTo(f.phone());
        assertThat(smsEvent.getTemplateCode()).isEqualTo("REFUND_SUCCEEDED");
        assertThat(smsEvent.getParams()).isEqualTo(Map.of("amount", smsAmount));

        assertThat(jdbc.sql("""
                SELECT COUNT(*) FROM ord_order_operate_log WHERE order_id = ? AND operate_type = 'REFUND_SUCCESS'
                AND operator_type = 'SYSTEM' AND to_content->>'$.status' = 'REFUNDED'
                AND to_content->>'$.refundAmount' = ? AND to_content->>'$.refundNo' = ?
                """).params(f.shop(), Long.toString(refundAmount), refundNo).query(Integer.class).single()).isOne();
        assertThat(jdbc.sql("SELECT order_id FROM ord_order_operate_log WHERE merchant_id = ? AND operate_type = 'CLOSE'")
                .param(f.merchant()).query(Long.class).list())
                .containsExactlyInAnyOrder(f.pay(), f.shop(), f.firstItem());
    }

    private Fixture createFixture(boolean pickupOrder, long payAmount, int firstQty, long firstCash,
                                  int secondQty, long secondCash, int usedPoints, boolean earnOriginalPoints) {
        long merchant = ids.nextId();
        long customer = ids.nextId();
        long warehouse = ids.nextId();
        long store = ids.nextId();
        long firstSku = ids.nextId();
        long secondSku = ids.nextId();
        long coupon = ids.nextId();
        String phone = "138" + String.format("%08d", customer % 100_000_000);
        String payNo = "%020d".formatted(ids.nextId());
        String subMchid = "settle-" + merchant;
        createdMerchants.add(merchant);
        createdCustomers.add(customer);

        return MerchantContext.callAs(merchant, () -> rcTx.execute(tx -> {
            ensureMerchant(merchant);
            jdbc.sql("""
                    INSERT INTO auth_customer (id, phone, nickname, status, deleted, created_at, updated_at)
                    VALUES (?, ?, '结算测试', 'ACTIVE', 0, NOW(3), NOW(3))
                    """).params(customer, phone).update();
            long member = members.ensureMember(customer);
            int totalQty = firstQty + secondQty;
            long totalGoods = payAmount + usedPoints + 20L;

            Order pay = buildOrder(OrderLevel.PAY, customer, member, warehouse, pickupOrder, totalQty,
                    totalGoods, 20L, usedPoints, payAmount);
            assertThat(orders.insertPayOrder(pay)).isOne();

            Order shop = buildOrder(OrderLevel.SHOP, customer, member, warehouse, pickupOrder, totalQty,
                    totalGoods, 20L, usedPoints, payAmount);
            shop.setParentOrderId(pay.getId());
            shop.setPayOrderId(pay.getId());
            shop.setPromotionDetail("{\"memberCouponId\":\"" + coupon + "\",\"couponAmount\":20}");
            if (pickupOrder) {
                shop.setPickupLocationId(store);
            }
            assertThat(orders.insertShopOrder(shop)).isOne();

            int firstPoints = secondQty > 0 ? 0 : usedPoints;
            int secondPoints = secondQty > 0 ? usedPoints : 0;
            long firstItemId = insertItem(pay.getId(), shop.getId(), customer, member, warehouse, pickupOrder,
                    firstSku, firstQty, firstCash + firstPoints + (secondQty > 0 ? 0L : 20L),
                    secondQty > 0 ? 0L : 20L, firstPoints, firstCash);
            long secondItemId = 0L;
            if (secondQty > 0) {
                secondItemId = insertItem(pay.getId(), shop.getId(), customer, member, warehouse, pickupOrder,
                        secondSku, secondQty, secondCash + secondPoints + 20L, 20L, secondPoints, secondCash);
            }

            jdbc.sql("""
                    INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                    VALUES (?, ?, ?, ?, 10, NOW(3), NOW(3))
                    """).params(ids.nextId(), merchant, warehouse, firstSku).update();
            stock.deduct(warehouse, List.of(new StockLine(firstSku, firstQty)), shop.getOrderNo());
            if (secondQty > 0) {
                jdbc.sql("""
                        INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                        VALUES (?, ?, ?, ?, 10, NOW(3), NOW(3))
                        """).params(ids.nextId(), merchant, warehouse, secondSku).update();
                stock.deduct(warehouse, List.of(new StockLine(secondSku, secondQty)), shop.getOrderNo() + "-2");
            }

            if (usedPoints > 0) {
                jdbc.sql("UPDATE mbr_member SET points_balance = ? WHERE id = ?").params(usedPoints, member).update();
                points.use(member, usedPoints, shop.getOrderNo());
            }
            if (earnOriginalPoints) {
                points.earn(member, payAmount, pay.getOrderNo());
            }

            LocalDateTime now = LocalDateTime.now(clock);
            jdbc.sql("""
                    INSERT INTO mkt_member_coupon (id, merchant_id, template_id, customer_id, member_id, status,
                        valid_start, valid_end, shop_order_id, used_at, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, 'USED', ?, ?, ?, ?, NOW(3), NOW(3))
                    """).params(coupon, merchant, ids.nextId(), customer, member, now.minusDays(1),
                    now.plusDays(1), shop.getId(), now).update();

            if (pickupOrder) {
                codes.createForOrder(shop.getId(), store);
                jdbc.sql("""
                        INSERT INTO store_pickup_slot_booking (id, merchant_id, location_id, slot_date, slot_start,
                            capacity, booked, created_at, updated_at)
                        VALUES (?, ?, ?, ?, '09:00', 3, 2, NOW(3), NOW(3))
                        """).params(ids.nextId(), merchant, store, now.toLocalDate()).update();
                jdbc.sql("""
                        INSERT INTO store_pickup_slot_reservation (id, merchant_id, location_id, slot_date, slot_start,
                            biz_no, status, created_at, updated_at)
                        VALUES (?, ?, ?, ?, '09:00', ?, 'RESERVED', NOW(3), NOW(3))
                        """).params(ids.nextId(), merchant, store, now.toLocalDate(), shop.getOrderNo()).update();
            }

            PayPayment payment = new PayPayment();
            payment.setPayNo(payNo);
            payment.setPayOrderId(pay.getId());
            payment.setChannel(PaymentChannelType.WECHAT_MOCK);
            payment.setScene(PayScene.H5);
            payment.setSubMchid(subMchid);
            payment.setChannelTradeNo("trade-" + payNo);
            payment.setAmount(payAmount);
            payment.setPaidAmount(payAmount);
            payment.setStatus(PaymentStatus.SUCCESS);
            payments.insert(payment);

            return new Fixture(merchant, customer, member, warehouse, store, firstSku, secondSku, coupon,
                    pay.getId(), pay.getOrderNo(), shop.getId(), firstItemId, secondItemId,
                    phone, payNo, subMchid, pickupOrder);
        }));
    }

    private long insertItem(long payId, long shopId, long customer, long member, long warehouse,
                            boolean pickupOrder, long skuId, int qty, long goodsAmount,
                            long promoAmount, int pointsUsed, long payAmount) {
        var snapshot = ItemSnapshot.builder().md5(UUID.randomUUID().toString().replace("-", ""))
                .title("商品").imageKey("item.png").specText("标准").specJson("{}").optionsJson("[]")
                .originalPrice(Math.max(10L, goodsAmount)).price(Math.max(10L, goodsAmount))
                .sevenDayReturn(true).presaleLeadMinutes(0).detail("{}").build();
        assertThat(snapshots.insert(snapshot)).isOne();
        Order item = buildOrder(OrderLevel.ITEM, customer, member, warehouse, pickupOrder, qty,
                goodsAmount, promoAmount, pointsUsed, payAmount);
        item.setParentOrderId(shopId);
        item.setPayOrderId(payId);
        item.setSnapshotId(snapshot.getId());
        item.setSkuId(skuId);
        item.setHqSkuId(ids.nextId());
        assertThat(orders.insertItemOrder(item)).isOne();
        return item.getId();
    }

    private Order buildOrder(OrderLevel level, long customer, long member, long warehouse,
                             boolean pickupOrder, int qty, long goodsAmount,
                             long promoAmount, int pointsUsed, long payAmount) {
        Order order = new Order();
        order.setId(ids.nextId());
        order.setOrderNo(numbers.next());
        order.setLevel(level);
        order.setCustomerId(customer);
        order.setMemberId(member);
        order.setLocationId(warehouse);
        order.setFulfillmentType(pickupOrder ? "PICKUP" : "EXPRESS");
        order.setQuantity(qty);
        order.setGoodsAmount(goodsAmount);
        order.setPromotionAmount(promoAmount);
        order.setPointsUsed(pointsUsed);
        order.setPointsAmount((long) pointsUsed);
        order.setFreightAmount(0L);
        order.setPayAmount(payAmount);
        order.setStatus(OrderStatus.PAID);
        order.setCreatedAt(LocalDateTime.now(clock));
        return order;
    }

    private ChannelRefund channelRefund(Fixture f, String refundNo, long amount,
                                        ChannelRefundStatus status, LocalDateTime refundedAt) {
        return new ChannelRefund(f.subMchid(), f.payNo(), refundNo, "ch-" + refundNo,
                "trade-" + f.payNo(), status, amount, 1000L, refundedAt);
    }

    private NotificationRequest notification(ChannelRefund refund) {
        String id = Long.toString(ids.nextId());
        createdNotifyIds.add(id);
        var request = new NotificationRequest("serial", "1", "nonce", id, "{\"id\":\"" + id + "\"}");
        when(channel.parseNotification(request)).thenReturn(
                new ChannelNotification(id, ChannelNotification.Type.REFUND, null, refund));
        return request;
    }

    private void postCallback(NotificationRequest request, int httpStatus, String code) throws Exception {
        mvc.perform(post("/api/callback/v1/payments/wechat")
                        .header("Wechatpay-Serial", request.serial())
                        .header("Wechatpay-Timestamp", request.timestamp())
                        .header("Wechatpay-Nonce", request.nonce())
                        .header("Wechatpay-Signature", request.signature())
                        .contentType("application/json")
                        .content(request.body()))
                .andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.code").value(code));
    }

    private String afterSaleStatus(long afterSaleId) {
        return jdbc.sql("SELECT status FROM ord_after_sale WHERE id = ?")
                .param(afterSaleId).query(String.class).single();
    }

    private int memberPointsBalance(long memberId) {
        return jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?")
                .param(memberId).query(Integer.class).single();
    }

    private int ledgerCount(long memberId, String bizType) {
        return jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE member_id = ? AND biz_type = ?")
                .params(memberId, bizType).query(Integer.class).single();
    }

    private int smsCount(long merchantId) {
        return jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ?")
                .params(merchantId, SmsNotificationEvent.TOPIC).query(Integer.class).single();
    }

    private int auditCount(long shopId, String operateType) {
        return jdbc.sql("SELECT COUNT(*) FROM ord_order_operate_log WHERE order_id = ? AND operate_type = ?")
                .params(shopId, operateType).query(Integer.class).single();
    }

    private List<Integer> orderVersions(long merchantId) {
        return jdbc.sql("SELECT version FROM ord_order WHERE merchant_id = ? ORDER BY id")
                .param(merchantId).query(Integer.class).list();
    }

    private static void reject(OrderErrorCode expected, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(expected));
    }

    private record RegisteredSale(long afterSaleId, String refundNo, long refundAmount) {
    }

    private record Fixture(long merchant, long customer, long member, long warehouse, long store,
                           long firstSku, long secondSku, long coupon, long pay, String payOrderNo,
                           long shop, long firstItem, long secondItem, String phone,
                           String payNo, String subMchid, boolean pickup) {
    }
}
