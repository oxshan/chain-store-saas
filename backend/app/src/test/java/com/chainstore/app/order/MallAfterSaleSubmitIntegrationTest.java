package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.notification.event.SmsNotificationEvent;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.dto.CreateDeliveryShipmentCmd;
import com.chainstore.fulfillment.api.dto.ShipmentItemCmd;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.order.api.AfterSaleRefundGateway;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.PayScene;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.enums.PaymentChannelType;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.model.PayPayment;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "chainstore.payment.wechat.base-url=http://localhost:8091",
        "chainstore.payment.wechat.mock-sub-merchant=true"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Timeout(60)
class MallAfterSaleSubmitIntegrationTest extends IntegrationTest {

    private static final LocalDateTime REFUNDED_AT = LocalDateTime.of(2026, 12, 19, 11, 0, 0);

    @MockitoBean PaymentChannel channel;

    @LocalServerPort int port;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired PlatformTransactionManager txManager;
    @Autowired MemberApi members;
    @Autowired PointsApi points;
    @Autowired StockApi stock;
    @Autowired ShipmentApi shipments;
    @Autowired OrderMapper orders;
    @Autowired ItemSnapshotMapper snapshots;
    @Autowired PayPaymentMapper payments;
    @Autowired AfterSaleRefundGateway refundGateway;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<Long> createdMerchants = new ArrayList<>();
    private final List<Long> createdCustomers = new ArrayList<>();
    private TransactionTemplate rcTx;

    @BeforeEach
    void setUp() {
        rcTx = new TransactionTemplate(txManager);
        rcTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        rcTx.setTimeout(15);
    }

    @AfterEach
    void cleanUp() {
        rcTx.executeWithoutResult(tx -> {
            for (long m : createdMerchants) {
                for (String table : List.of("sys_mq_outbox", "ord_order_operate_log", "ord_after_sale_item",
                        "ord_after_sale", "pay_refund", "pay_payment", "ful_shipment_item", "ful_shipment",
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
        http.close();
    }

    @Test
    void positiveRefundOnlyRegistersExecutesSettlesAndReplaysIdempotently() throws Exception {
        Fixture f = createFixture(1000L, 1, 1000L, 0, 0L, 10, true, true);
        when(channel.queryRefund(eq(f.subMchid()), any()))
                .thenThrow(new BizException(PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND))
                .thenAnswer(inv -> channelRefund(f, inv.getArgument(1), 1000L, ChannelRefundStatus.SUCCESS, REFUNDED_AT));
        when(channel.refund(any())).thenAnswer(inv -> {
            var cmd = (com.chainstore.payment.api.RefundCommand) inv.getArgument(0);
            return channelRefund(f, cmd.refundNo(), 1000L, ChannelRefundStatus.SUCCESS, REFUNDED_AT);
        });

        String key = key();
        String body = createBody(f.shop(), "REFUND_ONLY", f.firstItem(), 1, "  不想要了  ", "  未发货取消  ");
        var first = post(f.shopCode(), f.customerToken(), key, body);
        JsonNode data = assertOkData(first);
        assertThat(data.get("id").isString()).isTrue();
        long saleId = Long.parseLong(data.get("id").asString());
        assertThat(data.get("afterSaleNo").asString()).isNotBlank();
        assertThat(data.get("type").asString()).isEqualTo("REFUND_ONLY");
        assertThat(data.get("status").asString()).isEqualTo("REFUNDED");
        assertThat(data.get("refundAmount").asLong()).isEqualTo(1000L);
        assertThat(data.get("refundPoints").asInt()).isEqualTo(10);

        // 幂等重放返回完全一致结果且不二次触碰支付渠道。
        var replay = post(f.shopCode(), f.customerToken(), key, body);
        assertThat(replay.statusCode()).isEqualTo(200);
        assertThat(replay.headers().firstValue("Idempotency-Replayed")).contains("true");
        assertThat(json.readTree(replay.body()).get("data")).isEqualTo(data);
        verify(channel, times(1)).refund(any());

        // 校验全链路落库与结算闭环。
        var saleRow = jdbc.sql("SELECT status, reason, description FROM ord_after_sale WHERE id = ?")
                .param(saleId).query().singleRow();
        assertThat(saleRow)
                .containsEntry("status", "REFUNDED")
                .containsEntry("reason", "不想要了")
                .containsEntry("description", "未发货取消");
        assertThat(jdbc.sql("SELECT status FROM pay_refund WHERE after_sale_id = ?")
                .param(saleId).query(String.class).single()).isEqualTo("SUCCESS");
        MerchantContext.runAs(f.merchant(), () -> {
            assertThat(orders.selectPayOrderById(f.pay()).getStatus()).isEqualTo(OrderStatus.CLOSED);
            assertThat(orders.selectShopOrderByIdOnly(f.shop()).getStatus()).isEqualTo(OrderStatus.CLOSED);
            assertThat(orders.selectShopOrderByIdOnly(f.shop()).getReverseStatus()).isEqualTo("REFUNDED");
            assertThat(stock.available(f.warehouse(), List.of(f.firstSku()))).containsEntry(f.firstSku(), 10);
        });
        assertThat(jdbc.sql("SELECT status, shop_order_id FROM mkt_member_coupon WHERE id = ?")
                .param(f.coupon()).query().singleRow())
                .containsEntry("status", "UNUSED")
                .containsEntry("shop_order_id", null);
        // 原赠分 10 - 扣回 10 + 返还抵扣 10 = 10。
        assertThat(memberPointsBalance(f.member())).isEqualTo(10);
        assertThat(smsCount(f.merchant())).isOne();
    }

    @Test
    void zeroPayOrderRefundOnlySettlesInSameTxWithoutPaymentGateway() throws Exception {
        Fixture f = createFixture(0L, 1, 0L, 0, 0L, 10, false, false);
        String body = createBody(f.shop(), "REFUND_ONLY", f.firstItem(), 1, "零元单退款", null);

        JsonNode data = assertOkData(post(f.shopCode(), f.customerToken(), key(), body));
        long saleId = Long.parseLong(data.get("id").asString());
        assertThat(data.get("type").asString()).isEqualTo("REFUND_ONLY");
        assertThat(data.get("status").asString()).isEqualTo("REFUNDED");
        assertThat(data.get("refundAmount").asLong()).isZero();
        assertThat(data.get("refundPoints").asInt()).isEqualTo(10);

        verifyNoInteractions(channel);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE merchant_id = ?")
                .param(f.merchant()).query(Integer.class).single()).isZero();
        assertThat(afterSaleStatus(saleId)).isEqualTo("REFUNDED");
        MerchantContext.runAs(f.merchant(), () -> {
            assertThat(orders.selectPayOrderById(f.pay()).getStatus()).isEqualTo(OrderStatus.CLOSED);
            assertThat(orders.selectShopOrderByIdOnly(f.shop()).getStatus()).isEqualTo(OrderStatus.CLOSED);
            assertThat(stock.available(f.warehouse(), List.of(f.firstSku()))).containsEntry(f.firstSku(), 10);
        });
        assertThat(memberPointsBalance(f.member())).isEqualTo(10);
        assertThat(jdbc.sql("SELECT status FROM mkt_member_coupon WHERE id = ?")
                .param(f.coupon()).query(String.class).single()).isEqualTo("UNUSED");
        assertThat(smsCount(f.merchant())).isZero();
    }

    @Test
    void zeroCashLineOnPositivePaySettlesInSameTxWithoutPaymentGatewayOrCashSms() throws Exception {
        Fixture f = createFixture(1000L, 1, 1000L, 1, 0L, 10, true, true);
        String body = createBody(f.shop(), "REFUND_ONLY", f.secondItem(), 1, "退零现金积分行", "   ");

        JsonNode data = assertOkData(post(f.shopCode(), f.customerToken(), key(), body));
        long saleId = Long.parseLong(data.get("id").asString());
        assertThat(data.get("status").asString()).isEqualTo("REFUNDED");
        assertThat(data.get("refundAmount").asLong()).isZero();
        assertThat(data.get("refundPoints").asInt()).isEqualTo(10);

        verifyNoInteractions(channel);
        assertThat(jdbc.sql("SELECT description FROM ord_after_sale WHERE id = ?")
                .param(saleId).query().singleRow()).containsEntry("description", null);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE merchant_id = ?")
                .param(f.merchant()).query(Integer.class).single()).isZero();
        assertThat(afterSaleStatus(saleId)).isEqualTo("REFUNDED");
        MerchantContext.runAs(f.merchant(), () -> {
            assertThat(stock.available(f.warehouse(), List.of(f.secondSku()))).containsEntry(f.secondSku(), 10);
            Order shop = orders.selectShopOrderByIdOnly(f.shop());
            assertThat(shop.getStatus()).isEqualTo(OrderStatus.PAID);
            assertThat(shop.getReverseStatus()).isEqualTo("PARTIAL_REFUNDED");
        });
        // 原赠分 10 + 返还抵扣 10 = 20，无 EARN_REVOKE。
        assertThat(memberPointsBalance(f.member())).isEqualTo(20);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE member_id = ? AND biz_type = 'EARN_REVOKE'")
                .param(f.member()).query(Integer.class).single()).isZero();
        assertThat(smsCount(f.merchant())).isZero();
    }

    @Test
    void channelExecuteFailureDegradesToRefundingWithout500OrLosingAfterSale() throws Exception {
        Fixture f = createFixture(1000L, 1, 1000L, 0, 0L, 10, true, true);
        when(channel.queryRefund(eq(f.subMchid()), any()))
                .thenThrow(new BizException(PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND))
                .thenThrow(new BizException(PaymentErrorCode.CHANNEL_UNAVAILABLE));
        when(channel.refund(any())).thenThrow(new BizException(PaymentErrorCode.CHANNEL_UNAVAILABLE));

        String body = createBody(f.shop(), "REFUND_ONLY", f.firstItem(), 1, "渠道超时降级", null);
        JsonNode data = assertOkData(post(f.shopCode(), f.customerToken(), key(), body));
        long saleId = Long.parseLong(data.get("id").asString());
        assertThat(data.get("status").asString()).isEqualTo("REFUNDING");
        assertThat(data.get("refundAmount").asLong()).isEqualTo(1000L);

        assertThat(afterSaleStatus(saleId)).isEqualTo("REFUNDING");
        assertThat(jdbc.sql("SELECT status FROM pay_refund WHERE after_sale_id = ?")
                .param(saleId).query(String.class).single()).isEqualTo("PROCESSING");
        assertThat(jdbc.sql("SELECT reverse_status FROM ord_order WHERE id = ?")
                .param(f.shop()).query(String.class).single()).isEqualTo("IN_PROGRESS");
        assertThat(smsCount(f.merchant())).isZero();
    }

    @Test
    void refundRegistrationFailureRollsBackEntireApplication() throws Exception {
        Fixture f = createFixture(1000L, 1, 1000L, 0, 0L, 10, true, true);
        // 预先占满 1 分退款额度，触发本次 1000 分登记 REFUND_QUOTA_EXCEEDED。
        MerchantContext.runAs(f.merchant(), () -> rcTx.executeWithoutResult(
                tx -> refundGateway.register(f.pay(), ids.nextId(), 1L)));

        String body = createBody(f.shop(), "REFUND_ONLY", f.firstItem(), 1, "登记失败回滚", null);
        assertCode(post(f.shopCode(), f.customerToken(), key(), body),
                PaymentErrorCode.REFUND_QUOTA_EXCEEDED.code());

        verifyNoInteractions(channel);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_after_sale WHERE merchant_id = ?")
                .param(f.merchant()).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_after_sale_item WHERE merchant_id = ?")
                .param(f.merchant()).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order_operate_log WHERE merchant_id = ?")
                .param(f.merchant()).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT reverse_status FROM ord_order WHERE id = ?")
                .param(f.shop()).query(String.class).single()).isEqualTo("NONE");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE merchant_id = ?")
                .param(f.merchant()).query(Integer.class).single()).isOne();
    }

    @Test
    void returnRefundCreatesPendingReviewWithoutCallingPaymentAndReplaysIdempotently() throws Exception {
        Fixture f = createFixture(1000L, 1, 1000L, 0, 0L, 10, true, true);
        MerchantContext.runAs(f.merchant(), () -> rcTx.executeWithoutResult(tx -> {
            shipments.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                    .shopOrderId(f.shop()).companyCode("SF").waybillNo("SF" + f.shop())
                    .shippedBy(1L).items(List.of(new ShipmentItemCmd(f.firstItem(), 1))).build());
            jdbc.sql("UPDATE ord_order SET status = 'SHIPPED' WHERE id IN (?, ?, ?)")
                    .params(f.pay(), f.shop(), f.firstItem()).update();
        }));

        String key = key();
        String body = createBody(f.shop(), "RETURN_REFUND", f.firstItem(), 1, "  尺码不合  ", "  配件齐全  ");
        JsonNode data = assertOkData(post(f.shopCode(), f.customerToken(), key, body));
        long saleId = Long.parseLong(data.get("id").asString());
        assertThat(data.get("type").asString()).isEqualTo("RETURN_REFUND");
        assertThat(data.get("status").asString()).isEqualTo("PENDING_REVIEW");
        assertThat(data.get("refundAmount").asLong()).isEqualTo(1000L);
        assertThat(data.get("refundPoints").asInt()).isEqualTo(10);

        var replay = post(f.shopCode(), f.customerToken(), key, body);
        assertThat(replay.statusCode()).isEqualTo(200);
        assertThat(replay.headers().firstValue("Idempotency-Replayed")).contains("true");
        assertThat(json.readTree(replay.body()).get("data")).isEqualTo(data);

        verifyNoInteractions(channel);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_after_sale WHERE merchant_id = ?")
                .param(f.merchant()).query(Integer.class).single()).isOne();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE merchant_id = ?")
                .param(f.merchant()).query(Integer.class).single()).isZero();
        var saleRow = jdbc.sql("SELECT status, reason, description FROM ord_after_sale WHERE id = ?")
                .param(saleId).query().singleRow();
        assertThat(saleRow)
                .containsEntry("status", "PENDING_REVIEW")
                .containsEntry("reason", "尺码不合")
                .containsEntry("description", "配件齐全");
        assertThat(jdbc.sql("SELECT reverse_status FROM ord_order WHERE id = ?")
                .param(f.shop()).query(String.class).single()).isEqualTo("IN_PROGRESS");
    }

    @Test
    void enforcesAuthValidationIdempotencyKeyTenantCustomerAndShopStatus() throws Exception {
        Fixture f = createFixture(1000L, 1, 1000L, 0, 0L, 10, true, true);
        String valid = createBody(f.shop(), "REFUND_ONLY", f.firstItem(), 1, "原因", null);

        // 认证与幂等头
        assertThat(post(f.shopCode(), null, key(), valid).statusCode()).isEqualTo(401);
        assertThat(post(f.shopCode(), platformToken(), key(), valid).statusCode()).isEqualTo(401);
        assertCode(post(f.shopCode(), f.customerToken(), null, valid), 100003);

        // 参数校验
        assertCode(post(f.shopCode(), f.customerToken(), key(), "{}"), 100001);
        assertCode(post(f.shopCode(), f.customerToken(), key(),
                createBody(f.shop(), "INVALID", f.firstItem(), 1, "原因", null)), 100001);
        assertCode(post(f.shopCode(), f.customerToken(), key(), """
                {"shopOrderId":"%d","type":"REFUND_ONLY","items":[],"reason":"原因"}
                """.formatted(f.shop())), 100001);
        assertCode(post(f.shopCode(), f.customerToken(), key(),
                createBody(f.shop(), "REFUND_ONLY", f.firstItem(), 1, "   ", null)), 100001);
        assertCode(post(f.shopCode(), f.customerToken(), key(),
                createBody(f.shop(), "REFUND_ONLY", f.firstItem(), 1, "因".repeat(65), null)), 100001);
        assertCode(post(f.shopCode(), f.customerToken(), key(),
                createBody(f.shop(), "REFUND_ONLY", f.firstItem(), 1, "原因", "说".repeat(501))), 100001);
        assertCode(post(f.shopCode(), f.customerToken(), key(),
                valid.replace("\"" + f.shop() + "\"", "0")), 100001);
        assertCode(post(f.shopCode(), f.customerToken(), key(),
                valid.replace("\"" + f.shop() + "\"", "1.5")), 100002);

        // 跨商户、跨顾客、不存在店铺、停业店铺
        long otherMerchant = ids.nextId();
        createdMerchants.add(otherMerchant);
        String otherShopCode = shopCode(otherMerchant);
        assertCode(post(otherShopCode, f.customerToken(), key(), valid), 163001);
        assertCode(post(f.shopCode(), "Bearer " + tokens.issue(LoginUser.customer(f.customer() + 1)), key(), valid),
                163001);
        assertCode(post("t" + ids.nextId(), f.customerToken(), key(), valid), 113001);

        jdbc.sql("UPDATE plat_merchant SET status = 'SUSPENDED' WHERE id = ?").param(f.merchant()).update();
        assertCode(post(f.shopCode(), f.customerToken(), key(), valid), 111001);

        verifyNoInteractions(channel);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_after_sale WHERE merchant_id = ?")
                .param(f.merchant()).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE merchant_id = ?")
                .param(f.merchant()).query(Integer.class).single()).isZero();
    }

    private Fixture createFixture(long payAmount, int firstQty, long firstCash, int secondQty, long secondCash,
                                  int usedPoints, boolean earnOriginalPoints, boolean createPayment) {
        long merchant = ids.nextId();
        long customer = ids.nextId();
        long warehouse = ids.nextId();
        long firstSku = ids.nextId();
        long secondSku = ids.nextId();
        long coupon = ids.nextId();
        String phone = "138" + String.format("%08d", customer % 100_000_000);
        String payNo = "%020d".formatted(ids.nextId());
        String subMchid = "submit-" + merchant;
        createdMerchants.add(merchant);
        createdCustomers.add(customer);
        String code = shopCode(merchant);
        String customerToken = "Bearer " + tokens.issue(LoginUser.customer(customer));

        return MerchantContext.callAs(merchant, () -> rcTx.execute(tx -> {
            jdbc.sql("""
                    INSERT INTO auth_customer (id, phone, nickname, status, deleted, created_at, updated_at)
                    VALUES (?, ?, '售后提交测试', 'ACTIVE', 0, NOW(3), NOW(3))
                    """).params(customer, phone).update();
            long member = members.ensureMember(customer);
            int totalQty = firstQty + secondQty;
            long totalGoods = payAmount + usedPoints + 20L;

            Order pay = buildOrder(OrderLevel.PAY, customer, member, warehouse, totalQty, totalGoods, 20L,
                    usedPoints, payAmount);
            assertThat(orders.insertPayOrder(pay)).isOne();

            Order shop = buildOrder(OrderLevel.SHOP, customer, member, warehouse, totalQty, totalGoods, 20L,
                    usedPoints, payAmount);
            shop.setParentOrderId(pay.getId());
            shop.setPayOrderId(pay.getId());
            shop.setPromotionDetail("{\"memberCouponId\":\"" + coupon + "\",\"couponAmount\":20}");
            assertThat(orders.insertShopOrder(shop)).isOne();

            int firstPoints = secondQty > 0 ? 0 : usedPoints;
            int secondPoints = secondQty > 0 ? usedPoints : 0;
            long firstItemId = insertItem(pay.getId(), shop.getId(), customer, member, warehouse, firstSku,
                    firstQty, firstCash + firstPoints + (secondQty > 0 ? 0L : 20L),
                    secondQty > 0 ? 0L : 20L, firstPoints, firstCash);
            long secondItemId = 0L;
            if (secondQty > 0) {
                secondItemId = insertItem(pay.getId(), shop.getId(), customer, member, warehouse, secondSku,
                        secondQty, secondCash + secondPoints + 20L, 20L, secondPoints, secondCash);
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
            if (earnOriginalPoints && payAmount > 0) {
                points.earn(member, payAmount, pay.getOrderNo());
            }

            LocalDateTime now = LocalDateTime.now(clock);
            jdbc.sql("""
                    INSERT INTO mkt_member_coupon (id, merchant_id, template_id, customer_id, member_id, status,
                        valid_start, valid_end, shop_order_id, used_at, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, 'USED', ?, ?, ?, ?, NOW(3), NOW(3))
                    """).params(coupon, merchant, ids.nextId(), customer, member, now.minusDays(1),
                    now.plusDays(1), shop.getId(), now).update();

            if (createPayment) {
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
            }

            return new Fixture(merchant, code, customer, customerToken, member, warehouse, firstSku, secondSku,
                    coupon, pay.getId(), shop.getId(), firstItemId, secondItemId, payNo, subMchid);
        }));
    }

    private long insertItem(long payId, long shopId, long customer, long member, long warehouse, long skuId,
                            int qty, long goodsAmount, long promoAmount, int pointsUsed, long payAmount) {
        var snapshot = ItemSnapshot.builder().md5(UUID.randomUUID().toString().replace("-", ""))
                .title("商品").imageKey("item.png").specText("标准").specJson("{}").optionsJson("[]")
                .originalPrice(Math.max(10L, goodsAmount)).price(Math.max(10L, goodsAmount))
                .sevenDayReturn(true).presaleLeadMinutes(0).detail("{}").build();
        assertThat(snapshots.insert(snapshot)).isOne();
        Order item = buildOrder(OrderLevel.ITEM, customer, member, warehouse, qty, goodsAmount, promoAmount,
                pointsUsed, payAmount);
        item.setParentOrderId(shopId);
        item.setPayOrderId(payId);
        item.setSnapshotId(snapshot.getId());
        item.setSkuId(skuId);
        item.setHqSkuId(ids.nextId());
        assertThat(orders.insertItemOrder(item)).isOne();
        return item.getId();
    }

    private Order buildOrder(OrderLevel level, long customer, long member, long warehouse, int qty,
                             long goodsAmount, long promoAmount, int pointsUsed, long payAmount) {
        Order order = new Order();
        order.setId(ids.nextId());
        order.setOrderNo(numbers.next());
        order.setLevel(level);
        order.setCustomerId(customer);
        order.setMemberId(member);
        order.setLocationId(warehouse);
        order.setFulfillmentType("EXPRESS");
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

    private String createBody(long shopOrderId, String type, long itemOrderId, int quantity,
                              String reason, String description) {
        var item = Map.of("itemOrderId", Long.toString(itemOrderId), "quantity", quantity);
        if (description == null) {
            return json.writeValueAsString(Map.of(
                    "shopOrderId", Long.toString(shopOrderId),
                    "type", type,
                    "items", List.of(item),
                    "reason", reason));
        }
        return json.writeValueAsString(Map.of(
                "shopOrderId", Long.toString(shopOrderId),
                "type", type,
                "items", List.of(item),
                "reason", reason,
                "description", description));
    }

    private HttpResponse<String> post(String shopCode, String token, String idempotencyKey, String body)
            throws Exception {
        var builder = HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/api/mall/v1/" + shopCode + "/after-sales"))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            builder.header("Authorization", token);
        }
        if (idempotencyKey != null) {
            builder.header("Idempotency-Key", idempotencyKey);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode assertOkData(HttpResponse<String> response) {
        assertCode(response, 0);
        return json.readTree(response.body()).get("data");
    }

    private void assertCode(HttpResponse<String> response, int expectedCode) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(json.readTree(response.body()).get("code").asInt()).as(response.body()).isEqualTo(expectedCode);
    }

    private String afterSaleStatus(long afterSaleId) {
        return jdbc.sql("SELECT status FROM ord_after_sale WHERE id = ?")
                .param(afterSaleId).query(String.class).single();
    }

    private int memberPointsBalance(long memberId) {
        return jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?")
                .param(memberId).query(Integer.class).single();
    }

    private int smsCount(long merchantId) {
        return jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ?")
                .params(merchantId, SmsNotificationEvent.TOPIC).query(Integer.class).single();
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private record Fixture(long merchant, String shopCode, long customer, String customerToken, long member,
                           long warehouse, long firstSku, long secondSku, long coupon, long pay, long shop,
                           long firstItem, long secondItem, String payNo, String subMchid) {
    }
}
