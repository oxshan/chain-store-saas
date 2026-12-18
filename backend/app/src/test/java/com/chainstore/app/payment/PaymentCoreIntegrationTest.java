package com.chainstore.app.payment;

import static com.chainstore.common.tenant.MerchantContext.callAs;
import static com.chainstore.common.tenant.MerchantContext.runAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.marketing.api.MemberCouponApi;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.order.api.OrderLifecycleApi;
import com.chainstore.order.api.OrderPayApi;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.AfterSaleApplyService;
import com.chainstore.payment.api.ChannelNotification;
import com.chainstore.payment.api.ChannelOrder;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.ChannelTradeStatus;
import com.chainstore.payment.api.NotificationRequest;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.api.PrepayCommand;
import com.chainstore.payment.api.PrepayResult;
import com.chainstore.payment.api.RefundCommand;
import com.chainstore.payment.enums.PaymentCloseReason;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.internal.wechat.SubMerchantRegistrar;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.mapper.PayRefundMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.model.PayRefund;
import com.chainstore.payment.service.AfterSaleRefundService;
import com.chainstore.payment.service.PaymentReconcileService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Tag("integration")
@Timeout(40)
class PaymentCoreIntegrationTest extends IntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class StubChannelConfig {

        @Bean
        StubPaymentChannel stubPaymentChannel() {
            return new StubPaymentChannel();
        }

        @Bean
        @Primary
        RecordingSubMerchantRegistrar recordingSubMerchantRegistrar() {
            return new RecordingSubMerchantRegistrar();
        }
    }

    static class RecordingSubMerchantRegistrar implements SubMerchantRegistrar {
        final List<String> registered = new CopyOnWriteArrayList<>();

        @Override
        public void ensureRegistered(String subMchid, String name) {
            registered.add(subMchid + "|" + name);
        }

        void reset() {
            registered.clear();
        }
    }

    static class StubPaymentChannel implements PaymentChannel {
        final List<PrepayCommand> prepayCommands = new CopyOnWriteArrayList<>();
        final List<RefundCommand> refundCommands = new CopyOnWriteArrayList<>();
        final Map<String, ChannelOrder> queryOrders = new ConcurrentHashMap<>();
        final Map<String, ChannelNotification> notificationsBySignature = new ConcurrentHashMap<>();

        void reset() {
            prepayCommands.clear();
            refundCommands.clear();
            queryOrders.clear();
            notificationsBySignature.clear();
        }

        @Override
        public PrepayResult prepay(PrepayCommand command) {
            prepayCommands.add(command);
            return new PrepayResult("http://localhost:8091/mock/cashier?out_trade_no=" + command.payNo(), null);
        }

        @Override
        public ChannelOrder queryOrder(String subMerchantId, String payNo) {
            ChannelOrder order = queryOrders.get(payNo);
            if (order == null) {
                throw new BizException(PaymentErrorCode.CHANNEL_ORDER_NOT_FOUND);
            }
            return order;
        }

        @Override
        public void closeOrder(String subMerchantId, String payNo) {
        }

        @Override
        public ChannelRefund refund(RefundCommand command) {
            refundCommands.add(command);
            return new ChannelRefund(
                    command.subMerchantId(),
                    command.payNo(),
                    command.refundNo(),
                    "WX_REF_" + command.refundNo(),
                    "WX_TRD_" + command.payNo(),
                    ChannelRefundStatus.PROCESSING,
                    command.refundAmount(),
                    command.totalAmount(),
                    null);
        }

        @Override
        public ChannelRefund queryRefund(String subMerchantId, String refundNo) {
            throw new BizException(PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND);
        }

        @Override
        public ChannelNotification parseNotification(NotificationRequest request) {
            ChannelNotification notification = request.signature() == null
                    ? null
                    : notificationsBySignature.get(request.signature());
            if (notification == null) {
                throw new BizException(PaymentErrorCode.NOTIFICATION_INVALID);
            }
            return notification;
        }
    }

    private static final AtomicLong MERCHANTS = new AtomicLong(12910000L);
    private final long merchant = MERCHANTS.incrementAndGet();
    private final long otherMerchant = MERCHANTS.incrementAndGet();
    private final long customer = merchant * 100 + 1;
    private final long otherCustomer = merchant * 100 + 2;
    private final long member = merchant * 100 + 3;
    private final long coupon = merchant * 100 + 4;
    private final long storeId = merchant * 100 + 5;

    private String shop;
    private String otherShop;
    private String customerToken;
    private String otherCustomerToken;

    @Autowired StubPaymentChannel stubChannel;
    @Autowired RecordingSubMerchantRegistrar registrar;
    @Autowired PayPaymentMapper paymentMapper;
    @Autowired PayRefundMapper refundMapper;
    @Autowired AfterSaleRefundService registration;
    @Autowired PaymentReconcileService reconcileService;
    @Autowired OrderMapper orderMapper;
    @Autowired ItemSnapshotMapper snapshotMapper;
    @Autowired OrderPayApi orderPayApi;
    @Autowired OrderLifecycleApi orderLifecycleApi;
    @Autowired MemberCouponApi memberCouponApi;
    @Autowired MemberApi memberApi;
    @Autowired PointsApi pointsApi;
    @Autowired AfterSaleApplyService afterSaleApplyService;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator orderNoGenerator;
    @Autowired TransactionTemplate transactions;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;

    private final List<String> notifyIdsToClean = new ArrayList<>();

    @BeforeEach
    void setUp() {
        stubChannel.reset();
        registrar.reset();
        shop = shopCode(merchant);
        otherShop = shopCode(otherMerchant);
        jdbc.sql("UPDATE plat_merchant SET wx_sub_mchid = ? WHERE id = ?")
                .params("MOCK-" + shop, merchant).update();
        jdbc.sql("UPDATE plat_merchant SET wx_sub_mchid = ? WHERE id = ?")
                .params("1900009999", otherMerchant).update();
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code,
                    pickup_enabled, status, created_at, updated_at, deleted)
                VALUES (?, ?, 'STORE', 0, '徐汇旗舰店', ?, 1, 'ACTIVE', NOW(3), NOW(3), 0)
                """).params(storeId, merchant, "ST" + (storeId % 1000000)).update();
        customerToken = "Bearer " + tokens.issue(LoginUser.customer(customer));
        otherCustomerToken = "Bearer " + tokens.issue(LoginUser.customer(otherCustomer));
    }

    @AfterEach
    void tearDown() {
        for (String notifyId : notifyIdsToClean) {
            jdbc.sql("DELETE FROM pay_notify_log WHERE notification_id = ?").param(notifyId).update();
        }
        jdbc.sql("DELETE FROM pay_notify_log WHERE raw_body LIKE ?").param("%" + shop + "%").update();
        for (long m : List.of(merchant, otherMerchant)) {
            jdbc.sql("DELETE FROM pay_refund WHERE merchant_id = ?").param(m).update();
            jdbc.sql("DELETE FROM pay_payment WHERE merchant_id = ?").param(m).update();
            jdbc.sql("DELETE FROM sys_audit_log WHERE merchant_id = ?").param(m).update();
            jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id = ?").param(m).update();
            jdbc.sql("DELETE FROM ord_order_operate_log WHERE merchant_id = ?").param(m).update();
            jdbc.sql("DELETE FROM ord_after_sale_item WHERE merchant_id = ?").param(m).update();
            jdbc.sql("DELETE FROM ord_after_sale WHERE merchant_id = ?").param(m).update();
            jdbc.sql("DELETE FROM ord_order WHERE merchant_id = ? AND level IN ('ITEM', 'SHOP', 'PAY')").param(m).update();
            jdbc.sql("DELETE FROM ord_item_snapshot WHERE merchant_id = ?").param(m).update();
            jdbc.sql("DELETE FROM inv_stock_ledger WHERE merchant_id = ?").param(m).update();
            jdbc.sql("DELETE FROM inv_sku_stock WHERE merchant_id = ?").param(m).update();
            jdbc.sql("DELETE FROM mbr_points_ledger WHERE merchant_id = ?").param(m).update();
            jdbc.sql("DELETE FROM mbr_member WHERE merchant_id = ?").param(m).update();
            jdbc.sql("DELETE FROM mkt_member_coupon WHERE merchant_id = ?").param(m).update();
            jdbc.sql("DELETE FROM store_location WHERE merchant_id = ?").param(m).update();
            jdbc.sql("DELETE FROM plat_merchant WHERE id = ?").param(m).update();
        }
    }

    @Test
    void createH5PaymentValidatesReturnUrlRegistersMockSubMchidIsIdempotentAndRejectsZeroOrder() throws Exception {
        Order payOrder = seedOrderTree(merchant, customer, 1950L, false, true);
        String idempotencyKey = "pay-create-" + UUID.randomUUID();
        String returnUrl = "/s/" + shop + "/orders/" + payOrder.getId() + "/pay-result";

        // 1. Open-redirect returnUrl is rejected
        mvc.perform(post("/api/mall/v1/{shopCode}/payments", shop)
                        .header("Authorization", customerToken)
                        .header("Idempotency-Key", "bad-return-" + UUID.randomUUID())
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "payOrderId", payOrder.getId().toString(),
                                "scene", "H5",
                                "returnUrl", "https://evil.example/phish"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(PaymentErrorCode.INVALID_RETURN_URL.code()));

        // 2. Missing Idempotency-Key is rejected
        mvc.perform(post("/api/mall/v1/{shopCode}/payments", shop)
                        .header("Authorization", customerToken)
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("payOrderId", payOrder.getId().toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100003));

        // 3. Valid H5 payment creation
        MvcResult first = mvc.perform(post("/api/mall/v1/{shopCode}/payments", shop)
                        .header("Authorization", customerToken)
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "payOrderId", payOrder.getId().toString(),
                                "scene", "H5",
                                "returnUrl", returnUrl))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.payOrderId").value(payOrder.getId().toString()))
                .andExpect(jsonPath("$.data.payOrderNo").value(payOrder.getOrderNo()))
                .andExpect(jsonPath("$.data.amount").value(1950))
                .andExpect(jsonPath("$.data.status").value("CREATED"))
                .andReturn();
        JsonNode firstData = json.readTree(first.getResponse().getContentAsString()).get("data");
        String payNo = firstData.get("payNo").asString();
        assertThat(payNo).hasSize(20);
        assertThat(firstData.get("payUrl").asString())
                .contains("out_trade_no=" + payNo)
                .contains("&redirect_url=%2Fs%2F" + shop + "%2Forders%2F" + payOrder.getId() + "%2Fpay-result");
        assertThat(registrar.registered).containsExactly("MOCK-" + shop + "|测试商户 " + merchant);
        assertThat(stubChannel.prepayCommands).hasSize(1);

        // 4. @Idempotent replay returns same payment without calling prepay again
        MvcResult replay = mvc.perform(post("/api/mall/v1/{shopCode}/payments", shop)
                        .header("Authorization", customerToken)
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "payOrderId", payOrder.getId().toString(),
                                "scene", "H5",
                                "returnUrl", returnUrl))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.payNo").value(payNo))
                .andReturn();
        assertThat(json.readTree(replay.getResponse().getContentAsString()).get("data").get("paymentId").asString())
                .isEqualTo(firstData.get("paymentId").asString());
        assertThat(stubChannel.prepayCommands).hasSize(1);

        // 5. 0-yuan paid order cannot initiate channel payment
        Order zeroOrder = seedOrderTree(merchant, customer, 0L, true, false);
        mvc.perform(post("/api/mall/v1/{shopCode}/payments", shop)
                        .header("Authorization", customerToken)
                        .header("Idempotency-Key", "zero-order-" + UUID.randomUUID())
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("payOrderId", zeroOrder.getId().toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(163003));

        // 6. Unconfigured sub_mchid is rejected
        jdbc.sql("UPDATE plat_merchant SET wx_sub_mchid = NULL WHERE id = ?").param(merchant).update();
        mvc.perform(post("/api/mall/v1/{shopCode}/payments", shop)
                        .header("Authorization", customerToken)
                        .header("Idempotency-Key", "no-sub-" + UUID.randomUUID())
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("payOrderId", payOrder.getId().toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(PaymentErrorCode.SUB_MERCHANT_NOT_CONFIGURED.code()));
    }

    @Test
    void refundCallbackAuditsMismatchThenSettlesOnlyTheRegisteredAmount() throws Exception {
        long realMember = callAs(merchant, () -> memberApi.ensureMember(customer));
        Order order = seedPartialRefundOrderTree(merchant, customer, realMember, 300L, 2200L);
        String payNo = createPaymentViaHttp(order.getId());
        String sub = "MOCK-" + shop;
        String trade = "WX_" + payNo;
        stubChannel.queryOrders.put(payNo, new ChannelOrder(sub, payNo, trade, ChannelTradeStatus.PAID,
                "SUCCESS", 2500L, 2500L, LocalDateTime.now(clock), null));
        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{payOrderId}/payment-status", shop, order.getId())
                        .param("sync", "true").header("Authorization", customerToken))
                .andExpect(jsonPath("$.data.orderStatus").value("PAID"));
        runAs(merchant, () -> pointsApi.earn(realMember, 2500L, order.getOrderNo()));
        Order shopOrder = callAs(merchant, () -> orderMapper.selectShopOrdersByPayId(order.getId()).getFirst());
        Order refundItem = callAs(merchant, () -> orderMapper.selectItemsByShopId(shopOrder.getId(), storeId).stream()
                .filter(i -> Long.valueOf(300L).equals(i.getPayAmount())).findFirst().orElseThrow());
        var rcTx = new TransactionTemplate(transactionManager);
        rcTx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        String number = callAs(merchant, () -> rcTx.execute(tx -> {
            var sale = afterSaleApplyService.apply(shopOrder.getId(), customer, AfterSaleType.REFUND_ONLY,
                    List.of(new AfterSaleSelectionBO(refundItem.getId(), 1)), "部分退款", null);
            return registration.register(order.getId(), sale.getAfterSaleId(), 300L);
        }));
        refundCallback(new ChannelRefund(sub, payNo, number, "WX_" + number, trade,
                ChannelRefundStatus.CLOSED, 301, 2500, null), "FAILED");
        refundCallback(new ChannelRefund("1900009999", payNo, number, "WX_" + number, trade,
                ChannelRefundStatus.SUCCESS, 300, 2500, null), "FAILED");
        refundCallback(new ChannelRefund(sub, payNo, number, "WX_" + number, "other",
                ChannelRefundStatus.SUCCESS, 300, 2500, null), "FAILED");
        runAs(merchant, () -> {
            assertThat(refundMapper.selectByRefundNo(number).getStatus()).isEqualTo(RefundStatus.PROCESSING);
            assertThat(paymentMapper.selectByPayNo(payNo).getRefundedAmount()).isZero();
        });
        ChannelRefund success = new ChannelRefund(sub, payNo, number, "WX_" + number, trade,
                ChannelRefundStatus.SUCCESS, 300, 2500, LocalDateTime.now(clock).withNano(0));
        refundCallback(success, "PROCESSED");
        refundCallback(success, "DUPLICATE_IGNORED");
        runAs(merchant, () -> {
            PayRefund settled = refundMapper.selectByRefundNo(number);
            assertThat(settled.getStatus()).isEqualTo(RefundStatus.SUCCESS);
            assertThat(settled.getRefundedAt()).isEqualTo(success.refundedAt());
            assertThat(paymentMapper.selectByPayNo(payNo).getRefundedAmount()).isEqualTo(300L);
        });
        assertThat(stubChannel.refundCommands).isEmpty();
    }

    private Order seedPartialRefundOrderTree(long merchantId, long customerId, long memberId,
                                             long firstAmount, long secondAmount) {
        long total = firstAmount + secondAmount;
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
        LocalDateTime expiry = now.plusMinutes(30);
        return callAs(merchantId, () -> transactions.execute(status -> {
            Order pay = new Order();
            pay.setId(ids.nextId());
            pay.setOrderNo(orderNoGenerator.next());
            pay.setCreatedAt(now);
            pay.setLevel(OrderLevel.PAY);
            pay.setCustomerId(customerId);
            pay.setMemberId(memberId);
            pay.setQuantity(2);
            pay.setGoodsAmount(total);
            pay.setPromotionAmount(0L);
            pay.setPointsUsed(0);
            pay.setPointsAmount(0L);
            pay.setFreightAmount(0L);
            pay.setPayAmount(total);
            pay.setStatus(OrderStatus.CREATED);
            pay.setExpiredAt(expiry);
            pay.setVersion(0);
            assertThat(orderMapper.insertPayOrder(pay)).isOne();

            Order shopOrder = new Order();
            shopOrder.setId(ids.nextId());
            shopOrder.setOrderNo(orderNoGenerator.next());
            shopOrder.setCreatedAt(now);
            shopOrder.setLevel(OrderLevel.SHOP);
            shopOrder.setParentOrderId(pay.getId());
            shopOrder.setPayOrderId(pay.getId());
            shopOrder.setLocationId(storeId);
            shopOrder.setFulfillmentType("EXPRESS");
            shopOrder.setCustomerId(customerId);
            shopOrder.setMemberId(memberId);
            shopOrder.setQuantity(2);
            shopOrder.setGoodsAmount(total);
            shopOrder.setPromotionAmount(0L);
            shopOrder.setPointsUsed(0);
            shopOrder.setPointsAmount(0L);
            shopOrder.setFreightAmount(0L);
            shopOrder.setPayAmount(total);
            shopOrder.setStatus(OrderStatus.CREATED);
            shopOrder.setExpiredAt(expiry);
            shopOrder.setVersion(0);
            assertThat(orderMapper.insertShopOrder(shopOrder)).isOne();

            for (long itemAmount : List.of(firstAmount, secondAmount)) {
                long skuId = ids.nextId();
                ItemSnapshot snapshot = ItemSnapshot.builder()
                        .md5(UUID.randomUUID().toString().replace("-", ""))
                        .title("测试商品").imageKey("item.png").specText("标准").specJson("{}").optionsJson("[]")
                        .price(itemAmount).originalPrice(itemAmount).sevenDayReturn(true)
                        .presaleLeadMinutes(0).detail("{}").build();
                assertThat(snapshotMapper.insert(snapshot)).isOne();
                Order itemOrder = new Order();
                itemOrder.setId(ids.nextId());
                itemOrder.setOrderNo(orderNoGenerator.next());
                itemOrder.setCreatedAt(now);
                itemOrder.setLevel(OrderLevel.ITEM);
                itemOrder.setParentOrderId(shopOrder.getId());
                itemOrder.setPayOrderId(pay.getId());
                itemOrder.setLocationId(storeId);
                itemOrder.setFulfillmentType("EXPRESS");
                itemOrder.setProductId(skuId + 1);
                itemOrder.setSkuId(skuId);
                itemOrder.setHqProductId(skuId + 1);
                itemOrder.setHqSkuId(skuId);
                itemOrder.setSnapshotId(snapshot.getId());
                itemOrder.setCustomerId(customerId);
                itemOrder.setMemberId(memberId);
                itemOrder.setQuantity(1);
                itemOrder.setGoodsAmount(itemAmount);
                itemOrder.setPromotionAmount(0L);
                itemOrder.setPointsUsed(0);
                itemOrder.setPointsAmount(0L);
                itemOrder.setFreightAmount(0L);
                itemOrder.setPayAmount(itemAmount);
                itemOrder.setStatus(OrderStatus.CREATED);
                itemOrder.setVersion(0);
                assertThat(orderMapper.insertItemOrder(itemOrder)).isOne();
                jdbc.sql("""
                        INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                        VALUES (?, ?, ?, ?, 10, NOW(3), NOW(3))
                        """).params(ids.nextId(), merchantId, storeId, skuId).update();
            }
            return pay;
        }));
    }

    private void refundCallback(ChannelRefund refund, String result) throws Exception {
        String notificationId = UUID.randomUUID().toString();
        notifyIdsToClean.add(notificationId);
        stubChannel.notificationsBySignature.put(notificationId, new ChannelNotification(
                notificationId, ChannelNotification.Type.REFUND, null, refund));
        mvc.perform(post("/api/callback/v1/payments/wechat")
                        .header("Wechatpay-Signature", notificationId)
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("id", notificationId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"));
        assertThat(jdbc.sql("""
                SELECT process_result FROM pay_notify_log
                WHERE notification_id = ? AND biz_no = ? AND signature_valid = 1 AND notify_type = 'REFUND'
                """).params(notificationId, refund.refundNo()).query(String.class).single()).isEqualTo(result);
    }

    @Test
    void wechatCallbackSettlesOrderIdempotentlyAndLogsNotifyCost() throws Exception {
        Order payOrder = seedOrderTree(merchant, customer, 2500L, false, true);
        String payNo = createPaymentViaHttp(payOrder.getId());
        String sig = "sig-ok-" + UUID.randomUUID();
        String notifyId = "notify-" + UUID.randomUUID();
        notifyIdsToClean.add(notifyId);
        LocalDateTime paidAt = LocalDateTime.now(clock).withNano(0);
        stubChannel.notificationsBySignature.put(sig, new ChannelNotification(
                notifyId,
                ChannelNotification.Type.PAYMENT,
                new ChannelOrder("MOCK-" + shop, payNo, "WX_TRD_" + payNo, ChannelTradeStatus.PAID,
                        "SUCCESS", 2500L, 2500L, paidAt, null),
                null));

        // 1. Valid callback settles payment + 3-level order + coupon + outbox + notify log
        mvc.perform(post("/api/callback/v1/payments/wechat")
                        .header("Wechatpay-Serial", "SERIAL-1")
                        .header("Wechatpay-Timestamp", "1700000000")
                        .header("Wechatpay-Nonce", "nonce-1")
                        .header("Wechatpay-Signature", sig)
                        .contentType(APPLICATION_JSON)
                        .content("{\"id\":\"" + notifyId + "\",\"shop\":\"" + shop + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"));

        runAs(merchant, () -> {
            PayPayment settled = paymentMapper.selectByPayNo(payNo);
            assertThat(settled.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
            assertThat(settled.getPaidAmount()).isEqualTo(2500L);
            assertThat(settled.getChannelTradeNo()).isEqualTo("WX_TRD_" + payNo);
            assertThat(settled.getSuccessOrderId()).isEqualTo(payOrder.getId());
            assertThat(settled.getVersion()).isEqualTo(1);
            assertThat(orderPayApi.getPayOrderStatus(payOrder.getId()).getStatus()).isEqualTo(OrderStatus.PAID);
        });
        assertThat(jdbc.sql("SELECT status FROM mkt_member_coupon WHERE id = ? AND merchant_id = ?")
                .params(coupon, merchant).query(String.class).single()).isEqualTo("USED");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic = 'order-paid' AND msg_key = ?")
                .params(merchant, "order-paid:" + payOrder.getOrderNo()).query(Long.class).single()).isEqualTo(1L);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order_operate_log WHERE merchant_id = ? AND remark = ?")
                .params(merchant, payNo).query(Long.class).single()).isEqualTo(3L);

        // 2. Idempotent replay returns 200 and does NOT duplicate order/coupon/outbox/logs
        mvc.perform(post("/api/callback/v1/payments/wechat")
                        .header("Wechatpay-Serial", "SERIAL-1")
                        .header("Wechatpay-Timestamp", "1700000000")
                        .header("Wechatpay-Nonce", "nonce-1")
                        .header("Wechatpay-Signature", sig)
                        .contentType(APPLICATION_JSON)
                        .content("{\"id\":\"" + notifyId + "\",\"shop\":\"" + shop + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"));

        List<String> results = jdbc.sql(
                        "SELECT process_result FROM pay_notify_log WHERE notification_id = ? ORDER BY id ASC")
                .param(notifyId).query(String.class).list();
        assertThat(results).containsExactly("PROCESSED", "DUPLICATE_IGNORED");
        assertThat(jdbc.sql("SELECT cost_ms FROM pay_notify_log WHERE notification_id = ? ORDER BY id ASC LIMIT 1")
                .param(notifyId).query(Integer.class).single()).isGreaterThanOrEqualTo(0);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order_operate_log WHERE merchant_id = ? AND remark = ?")
                .params(merchant, payNo).query(Long.class).single()).isEqualTo(3L);
    }

    @Test
    void invalidSignatureAndAmountMismatchCallbacksAreRejectedWithAuditAndNotifyLogs() throws Exception {
        Order payOrder = seedOrderTree(merchant, customer, 3000L, false, false);
        String payNo = createPaymentViaHttp(payOrder.getId());

        // 1. Forged signature -> HTTP 400 + signature_valid=0 + zero business mutation
        mvc.perform(post("/api/callback/v1/payments/wechat")
                        .header("Wechatpay-Serial", "SERIAL-1")
                        .header("Wechatpay-Timestamp", "1700000000")
                        .header("Wechatpay-Nonce", "nonce-bad")
                        .header("Wechatpay-Signature", "forged-sig-" + shop)
                        .contentType(APPLICATION_JSON)
                        .content("{\"forged\":true,\"shop\":\"" + shop + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FAIL"));

        assertThat(jdbc.sql("""
                SELECT COUNT(*) FROM pay_notify_log
                WHERE signature_valid = 0 AND process_result = 'INVALID_SIGNATURE' AND raw_body LIKE ?
                """).param("%" + shop + "%").query(Long.class).single()).isEqualTo(1L);

        // 2. Amount mismatch -> refused + FAILED notify log + sys_audit_log alert
        String mismatchSig = "sig-mismatch-" + UUID.randomUUID();
        String mismatchNotifyId = "notify-mismatch-" + UUID.randomUUID();
        notifyIdsToClean.add(mismatchNotifyId);
        stubChannel.notificationsBySignature.put(mismatchSig, new ChannelNotification(
                mismatchNotifyId,
                ChannelNotification.Type.PAYMENT,
                new ChannelOrder("MOCK-" + shop, payNo, "WX_TRD_BAD_" + payNo, ChannelTradeStatus.PAID,
                        "SUCCESS", 100L, 100L, LocalDateTime.now(clock), null),
                null));

        mvc.perform(post("/api/callback/v1/payments/wechat")
                        .header("Wechatpay-Serial", "SERIAL-1")
                        .header("Wechatpay-Timestamp", "1700000000")
                        .header("Wechatpay-Nonce", "nonce-mismatch")
                        .header("Wechatpay-Signature", mismatchSig)
                        .contentType(APPLICATION_JSON)
                        .content("{\"id\":\"" + mismatchNotifyId + "\",\"shop\":\"" + shop + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"));

        runAs(merchant, () -> {
            assertThat(paymentMapper.selectByPayNo(payNo).getStatus()).isEqualTo(PaymentStatus.CREATED);
            assertThat(orderPayApi.getPayOrderStatus(payOrder.getId()).getStatus()).isEqualTo(OrderStatus.CREATED);
        });
        assertThat(jdbc.sql("SELECT process_result FROM pay_notify_log WHERE notification_id = ?")
                .param(mismatchNotifyId).query(String.class).single()).isEqualTo("FAILED");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_audit_log WHERE merchant_id = ? AND action = 'PAYMENT_VERIFY_MISMATCH'")
                .param(merchant).query(Long.class).single()).isEqualTo(1L);
    }

    @Test
    void activeStatusSyncAndScheduledReconcileCompensateMissingCallbacks() throws Exception {
        // 1. Active payment-status?sync=true compensation
        Order order1 = seedOrderTree(merchant, customer, 1800L, false, false);
        String payNo1 = createPaymentViaHttp(order1.getId());

        // sync=false does not query channel
        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{payOrderId}/payment-status", shop, order1.getId())
                        .param("sync", "false")
                        .header("Authorization", customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.pollState").value("PENDING"))
                .andExpect(jsonPath("$.data.orderStatus").value("CREATED"))
                .andExpect(jsonPath("$.data.latestPaymentStatus").value("CREATED"))
                .andExpect(jsonPath("$.data.latestPayNo").value(payNo1))
                .andExpect(jsonPath("$.data.pickupLocationName").value("徐汇旗舰店"));

        // Channel now reports PAID; sync=true settles order and returns SUCCESS
        LocalDateTime paidAt = LocalDateTime.now(clock).withNano(0);
        stubChannel.queryOrders.put(payNo1, new ChannelOrder(
                "MOCK-" + shop, payNo1, "WX_SYNC_" + payNo1, ChannelTradeStatus.PAID,
                "SUCCESS", 1800L, 1800L, paidAt, null));

        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{payOrderId}/payment-status", shop, order1.getId())
                        .param("sync", "true")
                        .header("Authorization", customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.pollState").value("SUCCESS"))
                .andExpect(jsonPath("$.data.orderStatus").value("PAID"))
                .andExpect(jsonPath("$.data.latestPaymentStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.data.payAmount").value(1800));

        // 2. Scheduled reconcile service scans CREATED payment older than 30s
        Order order2 = seedOrderTree(merchant, customer, 2200L, false, false);
        String payNo2 = createPaymentViaHttp(order2.getId());
        jdbc.sql("UPDATE pay_payment SET created_at = ? WHERE merchant_id = ? AND pay_no = ?")
                .params(LocalDateTime.now(clock).minusMinutes(2), merchant, payNo2).update();
        stubChannel.queryOrders.put(payNo2, new ChannelOrder(
                "MOCK-" + shop, payNo2, "WX_REC_" + payNo2, ChannelTradeStatus.PAID,
                "SUCCESS", 2200L, 2200L, paidAt, null));

        int synced = reconcileService.reconcilePendingPayments();
        assertThat(synced).isGreaterThanOrEqualTo(1);
        runAs(merchant, () -> {
            assertThat(paymentMapper.selectByPayNo(payNo2).getStatus()).isEqualTo(PaymentStatus.SUCCESS);
            assertThat(orderPayApi.getPayOrderStatus(order2.getId()).getStatus()).isEqualTo(OrderStatus.PAID);
        });
    }

    @Test
    void duplicatePaymentTriggersAutoRefundAndRefundCallbackUpdatesRefundedAmountIdempotently() throws Exception {
        Order payOrder = seedOrderTree(merchant, customer, 4500L, false, false);
        String payNo1 = createPaymentViaHttp(payOrder.getId());
        String payNo2 = createPaymentViaHttp(payOrder.getId());
        LocalDateTime paidAt = LocalDateTime.now(clock).withNano(0);

        String sig1 = "sig-dup-1-" + UUID.randomUUID();
        String notifyId1 = "notify-dup-1-" + UUID.randomUUID();
        notifyIdsToClean.add(notifyId1);
        stubChannel.notificationsBySignature.put(sig1, new ChannelNotification(
                notifyId1, ChannelNotification.Type.PAYMENT,
                new ChannelOrder("MOCK-" + shop, payNo1, "WX_DUP_1_" + payNo1, ChannelTradeStatus.PAID,
                        "SUCCESS", 4500L, 4500L, paidAt, null), null));

        String sig2 = "sig-dup-2-" + UUID.randomUUID();
        String notifyId2 = "notify-dup-2-" + UUID.randomUUID();
        notifyIdsToClean.add(notifyId2);
        stubChannel.notificationsBySignature.put(sig2, new ChannelNotification(
                notifyId2, ChannelNotification.Type.PAYMENT,
                new ChannelOrder("MOCK-" + shop, payNo2, "WX_DUP_2_" + payNo2, ChannelTradeStatus.PAID,
                        "SUCCESS", 4500L, 4500L, paidAt, null), null));

        // First payment succeeds
        mvc.perform(post("/api/callback/v1/payments/wechat")
                        .header("Wechatpay-Signature", sig1)
                        .contentType(APPLICATION_JSON)
                        .content("{\"id\":\"" + notifyId1 + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"));

        // Second payment for same order triggers duplicate auto-refund
        mvc.perform(post("/api/callback/v1/payments/wechat")
                        .header("Wechatpay-Signature", sig2)
                        .contentType(APPLICATION_JSON)
                        .content("{\"id\":\"" + notifyId2 + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"));

        // Replay second payment callback: must reuse SAME refundNo, no second pay_refund row
        mvc.perform(post("/api/callback/v1/payments/wechat")
                        .header("Wechatpay-Signature", sig2)
                        .contentType(APPLICATION_JSON)
                        .content("{\"id\":\"" + notifyId2 + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"));

        PayRefund autoRefund = com.chainstore.common.tenant.MerchantContext.callAs(merchant, () -> {
            PayPayment p1 = paymentMapper.selectByPayNo(payNo1);
            PayPayment p2 = paymentMapper.selectByPayNo(payNo2);
            assertThat(p1.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
            assertThat(p2.getStatus()).isEqualTo(PaymentStatus.CLOSED);
            assertThat(p2.getCloseReason()).isEqualTo(PaymentCloseReason.DUPLICATE_PAID);
            assertThat(p2.getChannelTradeNo()).isEqualTo("WX_DUP_2_" + payNo2);
            assertThat(p2.getPaidAmount()).isEqualTo(4500L);
            return refundMapper.selectAutoRefundByPaymentIdAndType(p2.getId(), RefundType.DUPLICATE_PAYMENT);
        });
        assertThat(autoRefund).isNotNull();
        assertThat(autoRefund.getAfterSaleId()).isNull();
        assertThat(autoRefund.getStatus()).isEqualTo(RefundStatus.PROCESSING);
        assertThat(autoRefund.getAmount()).isEqualTo(4500L);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE merchant_id = ? AND payment_id = ?")
                .params(merchant, autoRefund.getPaymentId()).query(Long.class).single()).isEqualTo(1L);
        assertThat(stubChannel.refundCommands)
                .extracting(RefundCommand::refundNo)
                .containsOnly(autoRefund.getRefundNo());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_audit_log WHERE merchant_id = ? AND action = 'PAYMENT_DUPLICATE_AUTO_REFUND'")
                .param(merchant).query(Long.class).single()).isEqualTo(1L);

        // Refund callback updates pay_refund -> SUCCESS and pay_payment.refunded_amount -> 4500 (idempotently)
        String refSig = "sig-ref-" + UUID.randomUUID();
        String refNotifyId = "notify-ref-" + UUID.randomUUID();
        notifyIdsToClean.add(refNotifyId);
        stubChannel.notificationsBySignature.put(refSig, new ChannelNotification(
                refNotifyId, ChannelNotification.Type.REFUND, null,
                new ChannelRefund("MOCK-" + shop, payNo2, autoRefund.getRefundNo(),
                        "WX_REF_DONE_" + autoRefund.getRefundNo(), "WX_DUP_2_" + payNo2,
                        ChannelRefundStatus.SUCCESS, 4500L, 4500L, paidAt)));

        mvc.perform(post("/api/callback/v1/payments/wechat")
                        .header("Wechatpay-Signature", refSig)
                        .contentType(APPLICATION_JSON)
                        .content("{\"id\":\"" + refNotifyId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"));

        // Replay refund callback: must NOT double-add refunded_amount
        mvc.perform(post("/api/callback/v1/payments/wechat")
                        .header("Wechatpay-Signature", refSig)
                        .contentType(APPLICATION_JSON)
                        .content("{\"id\":\"" + refNotifyId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"));

        runAs(merchant, () -> {
            PayRefund done = refundMapper.selectByRefundNo(autoRefund.getRefundNo());
            assertThat(done.getStatus()).isEqualTo(RefundStatus.SUCCESS);
            assertThat(done.getChannelRefundNo()).isEqualTo("WX_REF_DONE_" + autoRefund.getRefundNo());
            assertThat(done.getRefundedAt()).isEqualTo(paidAt);
            PayPayment p2 = paymentMapper.selectByPayNo(payNo2);
            assertThat(p2.getRefundedAmount()).isEqualTo(4500L);
        });
    }

    @Test
    void canceledOrderRaceTriggersAutoRefundAndAuditAlert() throws Exception {
        Order payOrder = seedOrderTree(merchant, customer, 3200L, false, false);
        String payNo = createPaymentViaHttp(payOrder.getId());

        // Buyer cancels order before payment callback arrives
        runAs(merchant, () -> orderLifecycleApi.cancelUnpaid(payOrder.getId(), "BUYER_CANCEL", "CUSTOMER", customer));

        String sig = "sig-cancel-" + UUID.randomUUID();
        String notifyId = "notify-cancel-" + UUID.randomUUID();
        notifyIdsToClean.add(notifyId);
        LocalDateTime paidAt = LocalDateTime.now(clock).withNano(0);
        stubChannel.notificationsBySignature.put(sig, new ChannelNotification(
                notifyId, ChannelNotification.Type.PAYMENT,
                new ChannelOrder("MOCK-" + shop, payNo, "WX_CANC_" + payNo, ChannelTradeStatus.PAID,
                        "SUCCESS", 3200L, 3200L, paidAt, null), null));

        mvc.perform(post("/api/callback/v1/payments/wechat")
                        .header("Wechatpay-Signature", sig)
                        .contentType(APPLICATION_JSON)
                        .content("{\"id\":\"" + notifyId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"));

        runAs(merchant, () -> {
            assertThat(orderPayApi.getPayOrderStatus(payOrder.getId()).getStatus()).isEqualTo(OrderStatus.CANCELED);
            PayPayment closed = paymentMapper.selectByPayNo(payNo);
            assertThat(closed.getStatus()).isEqualTo(PaymentStatus.CLOSED);
            assertThat(closed.getCloseReason()).isEqualTo(PaymentCloseReason.ORDER_CANCELED);
            assertThat(closed.getChannelTradeNo()).isEqualTo("WX_CANC_" + payNo);
            assertThat(closed.getPaidAmount()).isEqualTo(3200L);
            PayRefund refund = refundMapper.selectAutoRefundByPaymentIdAndType(closed.getId(), RefundType.CANCELED_RACE);
            assertThat(refund).isNotNull();
            assertThat(refund.getAfterSaleId()).isNull();
            assertThat(refund.getAmount()).isEqualTo(3200L);
            assertThat(refund.getStatus()).isEqualTo(RefundStatus.PROCESSING);
        });
        assertThat(stubChannel.refundCommands).hasSize(1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_audit_log WHERE merchant_id = ? AND action = 'PAYMENT_CANCELED_AUTO_REFUND'")
                .param(merchant).query(Long.class).single()).isEqualTo(1L);
        assertThat(jdbc.sql("SELECT process_result FROM pay_notify_log WHERE notification_id = ?")
                .param(notifyId).query(String.class).single()).isEqualTo("CANCELED_AUTO_REFUND");

        // C-end payment-status reports CLOSED pollState for canceled order
        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{payOrderId}/payment-status", shop, payOrder.getId())
                        .header("Authorization", customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.pollState").value("CLOSED"))
                .andExpect(jsonPath("$.data.orderStatus").value("CANCELED"));
    }

    @Test
    void concurrentDuplicatePaymentCallbacksKeepSingleSuccessAndAutoRefundLoser() throws Exception {
        Order payOrder = seedOrderTree(merchant, customer, 5100L, false, false);
        String payNo1 = createPaymentViaHttp(payOrder.getId());
        String payNo2 = createPaymentViaHttp(payOrder.getId());
        LocalDateTime paidAt = LocalDateTime.now(clock).withNano(0);

        String sig1 = "sig-conc-1-" + UUID.randomUUID();
        String notifyId1 = "notify-conc-1-" + UUID.randomUUID();
        notifyIdsToClean.add(notifyId1);
        stubChannel.notificationsBySignature.put(sig1, new ChannelNotification(
                notifyId1, ChannelNotification.Type.PAYMENT,
                new ChannelOrder("MOCK-" + shop, payNo1, "WX_CONC_1_" + payNo1, ChannelTradeStatus.PAID,
                        "SUCCESS", 5100L, 5100L, paidAt, null), null));

        String sig2 = "sig-conc-2-" + UUID.randomUUID();
        String notifyId2 = "notify-conc-2-" + UUID.randomUUID();
        notifyIdsToClean.add(notifyId2);
        stubChannel.notificationsBySignature.put(sig2, new ChannelNotification(
                notifyId2, ChannelNotification.Type.PAYMENT,
                new ChannelOrder("MOCK-" + shop, payNo2, "WX_CONC_2_" + payNo2, ChannelTradeStatus.PAID,
                        "SUCCESS", 5100L, 5100L, paidAt, null), null));

        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        try {
            var f1 = pool.submit(() -> {
                barrier.await(5, java.util.concurrent.TimeUnit.SECONDS);
                mvc.perform(post("/api/callback/v1/payments/wechat")
                                .header("Wechatpay-Signature", sig1)
                                .contentType(APPLICATION_JSON)
                                .content("{\"id\":\"" + notifyId1 + "\"}"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.code").value("SUCCESS"));
                return null;
            });
            var f2 = pool.submit(() -> {
                barrier.await(5, java.util.concurrent.TimeUnit.SECONDS);
                mvc.perform(post("/api/callback/v1/payments/wechat")
                                .header("Wechatpay-Signature", sig2)
                                .contentType(APPLICATION_JSON)
                                .content("{\"id\":\"" + notifyId2 + "\"}"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.code").value("SUCCESS"));
                return null;
            });
            f1.get(15, java.util.concurrent.TimeUnit.SECONDS);
            f2.get(15, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        }

        runAs(merchant, () -> {
            PayPayment p1 = paymentMapper.selectByPayNo(payNo1);
            PayPayment p2 = paymentMapper.selectByPayNo(payNo2);
            List<PaymentStatus> statuses = List.of(p1.getStatus(), p2.getStatus());
            assertThat(statuses).containsExactlyInAnyOrder(PaymentStatus.SUCCESS, PaymentStatus.CLOSED);
            PayPayment loser = p1.getStatus() == PaymentStatus.CLOSED ? p1 : p2;
            assertThat(loser.getCloseReason()).isEqualTo(PaymentCloseReason.DUPLICATE_PAID);
            PayRefund refund = refundMapper.selectAutoRefundByPaymentIdAndType(loser.getId(), RefundType.DUPLICATE_PAYMENT);
            assertThat(refund).isNotNull();
            assertThat(refund.getAmount()).isEqualTo(5100L);
            assertThat(orderPayApi.getPayOrderStatus(payOrder.getId()).getStatus()).isEqualTo(OrderStatus.PAID);
        });
        assertThat(stubChannel.refundCommands).hasSize(1);
    }

    @Test
    void enforcesMerchantIsolationAndCustomerOwnership() throws Exception {
        Order payOrder = seedOrderTree(merchant, customer, 1200L, false, false);
        String payNo = createPaymentViaHttp(payOrder.getId());

        // Another customer in same shop cannot create payment or query status
        mvc.perform(post("/api/mall/v1/{shopCode}/payments", shop)
                        .header("Authorization", otherCustomerToken)
                        .header("Idempotency-Key", "iso-cust-" + UUID.randomUUID())
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("payOrderId", payOrder.getId().toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(163001));

        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{payOrderId}/payment-status", shop, payOrder.getId())
                        .header("Authorization", otherCustomerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(163001));

        // Another merchant's shop cannot create payment or query status
        mvc.perform(post("/api/mall/v1/{shopCode}/payments", otherShop)
                        .header("Authorization", customerToken)
                        .header("Idempotency-Key", "iso-mch-" + UUID.randomUUID())
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("payOrderId", payOrder.getId().toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(163001));

        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{payOrderId}/payment-status", otherShop, payOrder.getId())
                        .header("Authorization", customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(163001));

        // Direct mapper queries under otherMerchant cannot see merchant's pay_payment
        runAs(otherMerchant, () -> {
            assertThat(paymentMapper.selectByPayNo(payNo)).isNull();
            assertThat(paymentMapper.selectLatestByPayOrderId(payOrder.getId())).isNull();
        });
    }

    private String createPaymentViaHttp(long payOrderId) throws Exception {
        MvcResult result = mvc.perform(post("/api/mall/v1/{shopCode}/payments", shop)
                        .header("Authorization", customerToken)
                        .header("Idempotency-Key", "pay-" + UUID.randomUUID())
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("payOrderId", Long.toString(payOrderId)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("data").get("payNo").asString();
    }

    private Order seedOrderTree(long merchantId, long customerId, long payAmount, boolean alreadyPaid, boolean withCoupon) {
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
        LocalDateTime expiry = alreadyPaid ? null : now.plusMinutes(30);
        return com.chainstore.common.tenant.MerchantContext.callAs(merchantId, () -> transactions.execute(status -> {
            Order pay = new Order();
            pay.setId(ids.nextId());
            pay.setOrderNo(orderNoGenerator.next());
            pay.setCreatedAt(now);
            pay.setLevel(OrderLevel.PAY);
            pay.setCustomerId(customerId);
            pay.setMemberId(member);
            pay.setQuantity(1);
            pay.setGoodsAmount(payAmount);
            pay.setPromotionAmount(0L);
            pay.setPointsUsed(0);
            pay.setPointsAmount(0L);
            pay.setFreightAmount(0L);
            pay.setPayAmount(payAmount);
            pay.setStatus(alreadyPaid ? OrderStatus.PAID : OrderStatus.CREATED);
            pay.setPayTime(alreadyPaid ? now : null);
            pay.setExpiredAt(expiry);
            pay.setVersion(0);
            assertThat(orderMapper.insertPayOrder(pay)).isOne();

            ItemSnapshot snapshot = ItemSnapshot.builder()
                    .md5(UUID.randomUUID().toString().replace("-", ""))
                    .title("测试蛋糕")
                    .imageKey("cake.png")
                    .specText("6寸")
                    .specJson("{}")
                    .optionsJson("[]")
                    .price(payAmount)
                    .originalPrice(payAmount)
                    .sevenDayReturn(false)
                    .presaleLeadMinutes(0)
                    .detail("{}")
                    .build();
            assertThat(snapshotMapper.insert(snapshot)).isOne();

            Order shopOrder = new Order();
            shopOrder.setId(ids.nextId());
            shopOrder.setOrderNo(orderNoGenerator.next());
            shopOrder.setCreatedAt(now);
            shopOrder.setLevel(OrderLevel.SHOP);
            shopOrder.setParentOrderId(pay.getId());
            shopOrder.setPayOrderId(pay.getId());
            shopOrder.setLocationId(storeId);
            shopOrder.setPickupLocationId(storeId);
            shopOrder.setFulfillmentType("PICKUP");
            shopOrder.setPickupDate(LocalDate.of(2026, 12, 18));
            shopOrder.setPickupSlotStart(LocalTime.of(14, 0));
            shopOrder.setPickupSlotEnd(LocalTime.of(15, 0));
            shopOrder.setCustomerId(customerId);
            shopOrder.setMemberId(member);
            shopOrder.setQuantity(1);
            shopOrder.setGoodsAmount(payAmount);
            shopOrder.setPromotionAmount(0L);
            shopOrder.setPointsUsed(0);
            shopOrder.setPointsAmount(0L);
            shopOrder.setFreightAmount(0L);
            shopOrder.setPayAmount(payAmount);
            shopOrder.setStatus(alreadyPaid ? OrderStatus.PAID : OrderStatus.CREATED);
            shopOrder.setPayTime(alreadyPaid ? now : null);
            shopOrder.setExpiredAt(expiry);
            shopOrder.setVersion(0);
            if (withCoupon) {
                shopOrder.setPromotionDetail("{\"memberCouponId\":\"%d\",\"couponAmount\":0}".formatted(coupon));
            }
            assertThat(orderMapper.insertShopOrder(shopOrder)).isOne();

            Order itemOrder = new Order();
            itemOrder.setId(ids.nextId());
            itemOrder.setOrderNo(orderNoGenerator.next());
            itemOrder.setCreatedAt(now);
            itemOrder.setLevel(OrderLevel.ITEM);
            itemOrder.setParentOrderId(shopOrder.getId());
            itemOrder.setPayOrderId(pay.getId());
            itemOrder.setLocationId(storeId);
            itemOrder.setFulfillmentType("PICKUP");
            itemOrder.setProductId(storeId + 10);
            itemOrder.setSkuId(storeId + 11);
            itemOrder.setHqProductId(storeId + 10);
            itemOrder.setHqSkuId(storeId + 11);
            itemOrder.setSnapshotId(snapshot.getId());
            itemOrder.setCustomerId(customerId);
            itemOrder.setMemberId(member);
            itemOrder.setQuantity(1);
            itemOrder.setGoodsAmount(payAmount);
            itemOrder.setPromotionAmount(0L);
            itemOrder.setPointsUsed(0);
            itemOrder.setPointsAmount(0L);
            itemOrder.setFreightAmount(0L);
            itemOrder.setPayAmount(payAmount);
            itemOrder.setStatus(alreadyPaid ? OrderStatus.PAID : OrderStatus.CREATED);
            itemOrder.setPayTime(alreadyPaid ? now : null);
            itemOrder.setVersion(0);
            assertThat(orderMapper.insertItemOrder(itemOrder)).isOne();

            if (withCoupon) {
                jdbc.sql("""
                        INSERT INTO mkt_member_coupon (id, merchant_id, template_id, customer_id, member_id, status,
                            valid_start, valid_end, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, 'UNUSED', ?, ?, NOW(3), NOW(3))
                        """).params(coupon, merchantId, coupon + 10, customerId, member,
                        now.minusDays(1), now.plusDays(1)).update();
                memberCouponApi.lock(customerId, coupon, shopOrder.getId());
            }
            return pay;
        }));
    }
}
