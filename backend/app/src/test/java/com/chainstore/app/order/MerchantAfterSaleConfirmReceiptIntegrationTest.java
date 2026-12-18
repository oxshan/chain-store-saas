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
import com.chainstore.order.dto.ReturnShipmentReqDTO;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.ReturnShipmentService;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.PayScene;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.api.RefundCommand;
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
import java.util.concurrent.ThreadLocalRandom;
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
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "chainstore.payment.wechat.base-url=http://localhost:8091",
        "chainstore.payment.wechat.mock-sub-merchant=true"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Timeout(60)
class MerchantAfterSaleConfirmReceiptIntegrationTest extends IntegrationTest {

    private static final LocalDateTime REFUNDED_AT = LocalDateTime.of(2026, 12, 19, 12, 0, 0);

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
    @Autowired ReturnShipmentService returnShipments;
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
                jdbc.sql("DELETE FROM auth_staff_location_relation WHERE merchant_id = ?").param(m).update();
                jdbc.sql("DELETE FROM auth_merchant_staff WHERE merchant_id = ?").param(m).update();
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
    void positiveConfirmReceiptRegistersExecutesSettlesAndReplaysIdempotently() throws Exception {
        Fixture f = createPendingReceiveFixture(1000L, 1, 1000L, 0, 0L, 10, true, true, false);
        when(channel.queryRefund(eq(f.subMchid()), any()))
                .thenThrow(new BizException(PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND))
                .thenAnswer(inv -> channelRefund(f, inv.getArgument(1), 1000L, ChannelRefundStatus.SUCCESS, REFUNDED_AT));
        when(channel.refund(any())).thenAnswer(inv -> {
            RefundCommand cmd = inv.getArgument(0);
            return channelRefund(f, cmd.refundNo(), 1000L, ChannelRefundStatus.SUCCESS, REFUNDED_AT);
        });

        String key = key();
        assertCode(postConfirmReceipt(f.sale(), f.ownerToken(), key), 0);

        // 幂等重放返回 0 且不再触碰支付渠道。
        var replay = postConfirmReceipt(f.sale(), f.ownerToken(), key);
        assertCode(replay, 0);
        assertThat(replay.headers().firstValue("Idempotency-Replayed")).contains("true");
        verify(channel, times(1)).refund(any());

        // 验证全套自动闭环。
        assertThat(afterSaleStatus(f.sale())).isEqualTo("REFUNDED");
        assertThat(jdbc.sql("SELECT status FROM pay_refund WHERE after_sale_id = ?")
                .param(f.sale()).query(String.class).single()).isEqualTo("SUCCESS");
        MerchantContext.runAs(f.merchant(), () -> {
            assertThat(orders.selectPayOrderById(f.pay()).getStatus()).isEqualTo(OrderStatus.CLOSED);
            assertThat(orders.selectShopOrderByIdOnly(f.shop()).getStatus()).isEqualTo(OrderStatus.CLOSED);
            assertThat(orders.selectShopOrderByIdOnly(f.shop()).getReverseStatus()).isEqualTo("REFUNDED");
            assertThat(stock.available(f.warehouse(), List.of(f.firstSku()))).containsEntry(f.firstSku(), 10);
        });
        assertThat(memberPointsBalance(f.member())).isEqualTo(10);
        assertThat(jdbc.sql("SELECT status FROM mkt_member_coupon WHERE id = ?")
                .param(f.coupon()).query(String.class).single()).isEqualTo("UNUSED");
        assertThat(smsCount(f.merchant())).isOne();
        assertThat(auditTypes(f.shop())).contains("CONFIRM_RECEIPT", "REFUND_SUCCESS", "CLOSE");
    }

    @Test
    void zeroPayConfirmReceiptSettlesInSameTxWithoutPaymentGateway() throws Exception {
        Fixture f = createPendingReceiveFixture(0L, 1, 0L, 0, 0L, 10, false, false, false);

        assertCode(postConfirmReceipt(f.sale(), f.ownerToken(), key()), 0);

        verifyNoInteractions(channel);
        assertThat(afterSaleStatus(f.sale())).isEqualTo("REFUNDED");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE merchant_id = ?")
                .param(f.merchant()).query(Integer.class).single()).isZero();
        MerchantContext.runAs(f.merchant(), () -> {
            assertThat(orders.selectPayOrderById(f.pay()).getStatus()).isEqualTo(OrderStatus.CLOSED);
            assertThat(orders.selectShopOrderByIdOnly(f.shop()).getStatus()).isEqualTo(OrderStatus.CLOSED);
            assertThat(stock.available(f.warehouse(), List.of(f.firstSku()))).containsEntry(f.firstSku(), 10);
        });
        assertThat(memberPointsBalance(f.member())).isEqualTo(10);
        assertThat(jdbc.sql("SELECT status FROM mkt_member_coupon WHERE id = ?")
                .param(f.coupon()).query(String.class).single()).isEqualTo("UNUSED");
        assertThat(smsCount(f.merchant())).isZero();
        assertThat(auditTypes(f.shop())).contains("CONFIRM_RECEIPT", "REFUND_SUCCESS", "CLOSE");
    }

    @Test
    void zeroCashLineOnPositivePayConfirmReceiptSettlesInSameTxWithoutPaymentGatewayOrCashSms() throws Exception {
        Fixture f = createPendingReceiveFixture(1000L, 1, 1000L, 1, 0L, 10, true, true, true);

        assertCode(postConfirmReceipt(f.sale(), f.ownerToken(), key()), 0);

        verifyNoInteractions(channel);
        assertThat(afterSaleStatus(f.sale())).isEqualTo("REFUNDED");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE merchant_id = ?")
                .param(f.merchant()).query(Integer.class).single()).isZero();
        MerchantContext.runAs(f.merchant(), () -> {
            assertThat(stock.available(f.warehouse(), List.of(f.secondSku()))).containsEntry(f.secondSku(), 10);
            Order shop = orders.selectShopOrderByIdOnly(f.shop());
            assertThat(shop.getStatus()).isEqualTo(OrderStatus.SHIPPED);
            assertThat(shop.getReverseStatus()).isEqualTo("PARTIAL_REFUNDED");
        });
        // 原赠分 10 + 返还抵扣 10 = 20，无 EARN_REVOKE。
        assertThat(memberPointsBalance(f.member())).isEqualTo(20);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE member_id = ? AND biz_type = 'EARN_REVOKE'")
                .param(f.member()).query(Integer.class).single()).isZero();
        assertThat(smsCount(f.merchant())).isZero();
    }

    @Test
    void transientChannelErrorKeepsRefundingWithout500() throws Exception {
        Fixture f = createPendingReceiveFixture(1000L, 1, 1000L, 0, 0L, 10, true, true, false);
        when(channel.queryRefund(eq(f.subMchid()), any()))
                .thenThrow(new BizException(PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND))
                .thenThrow(new BizException(PaymentErrorCode.CHANNEL_UNAVAILABLE));
        when(channel.refund(any())).thenThrow(new BizException(PaymentErrorCode.CHANNEL_UNAVAILABLE));

        assertCode(postConfirmReceipt(f.sale(), f.ownerToken(), key()), 0);

        assertThat(afterSaleStatus(f.sale())).isEqualTo("REFUNDING");
        assertThat(jdbc.sql("SELECT status FROM pay_refund WHERE after_sale_id = ?")
                .param(f.sale()).query(String.class).single()).isEqualTo("PROCESSING");
        assertThat(auditTypes(f.shop())).contains("CONFIRM_RECEIPT").doesNotContain("REFUND_SUCCESS");
        assertThat(smsCount(f.merchant())).isZero();

        // 已处于 REFUNDING 时用新 Idempotency-Key 重复确认收货，走 initiateRefund=false 幂等分支，不重复登记退款单或调用渠道。
        assertCode(postConfirmReceipt(f.sale(), f.ownerToken(), key()), 0);
        verify(channel, times(1)).refund(any());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE after_sale_id = ?")
                .param(f.sale()).query(Integer.class).single()).isOne();
    }

    @Test
    void refundRegistrationFailureRollsBackReceiptConfirmation() throws Exception {
        Fixture f = createPendingReceiveFixture(1000L, 1, 1000L, 0, 0L, 10, true, true, false);
        // 预先占用 1 分额度，触发 1000 分退款登记失败。
        MerchantContext.runAs(f.merchant(), () -> rcTx.executeWithoutResult(
                tx -> refundGateway.register(f.pay(), ids.nextId(), 1L)));

        assertCode(postConfirmReceipt(f.sale(), f.ownerToken(), key()),
                PaymentErrorCode.REFUND_QUOTA_EXCEEDED.code());

        verifyNoInteractions(channel);
        assertThat(afterSaleStatus(f.sale())).isEqualTo("PENDING_RECEIVE");
        assertThat(auditTypes(f.shop())).doesNotContain("CONFIRM_RECEIPT");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE merchant_id = ?")
                .param(f.merchant()).query(Integer.class).single()).isOne();
    }

    @Test
    void enforcesAuthPermissionScopeIdempotencyKeyAndNonPendingReceiveStates() throws Exception {
        Fixture f = createPendingReceiveFixture(1000L, 1, 1000L, 0, 0L, 10, true, true, false);

        // 401 / 403 / 缺 Idempotency-Key
        assertThat(postConfirmReceipt(f.sale(), null, key()).statusCode()).isEqualTo(401);
        assertThat(postConfirmReceipt(f.sale(), merchantToken(f.merchant(), "CLERK"), key()).statusCode())
                .isEqualTo(403);
        assertCode(postConfirmReceipt(f.sale(), f.ownerToken(), null), 100003);

        // 跨商户 / 越门店 / 不存在售后单 → ORDER_NOT_FOUND (163001)
        long otherMerchant = nextMerchantId();
        createdMerchants.add(otherMerchant);
        assertCode(postConfirmReceipt(f.sale(), merchantToken(otherMerchant), key()), 163001);

        String otherManager = merchantToken(f.merchant(), "STORE_MANAGER");
        long managerId = ensureStaff(f.merchant(), "STORE_MANAGER");
        jdbc.sql("""
                INSERT INTO auth_staff_location_relation (id, merchant_id, staff_id, location_id, created_at, updated_at)
                VALUES (?, ?, ?, ?, NOW(3), NOW(3))
                """).params(ids.nextId(), f.merchant(), managerId, f.warehouse() + 1).update();
        assertCode(postConfirmReceipt(f.sale(), otherManager, key()), 163001);
        assertCode(postConfirmReceipt(ids.nextId(), f.ownerToken(), key()), 163001);

        // 非 PENDING_RECEIVE 状态与 REFUND_ONLY → ORDER_STATUS_CONFLICT (163003)
        for (String status : List.of("PENDING_REVIEW", "PENDING_RETURN", "REFUNDED", "REJECTED", "CANCELLED")) {
            jdbc.sql("UPDATE ord_after_sale SET status = ? WHERE id = ?").params(status, f.sale()).update();
            assertCode(postConfirmReceipt(f.sale(), f.ownerToken(), key()), 163003);
        }
        jdbc.sql("UPDATE ord_after_sale SET type = 'REFUND_ONLY', status = 'PENDING_RECEIVE' WHERE id = ?")
                .param(f.sale()).update();
        assertCode(postConfirmReceipt(f.sale(), f.ownerToken(), key()), 163003);

        verifyNoInteractions(channel);
        assertThat(auditTypes(f.shop())).doesNotContain("CONFIRM_RECEIPT");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE merchant_id = ?")
                .param(f.merchant()).query(Integer.class).single()).isZero();
    }

    private Fixture createPendingReceiveFixture(long payAmount, int firstQty, long firstCash, int secondQty,
                                                long secondCash, int usedPoints, boolean earnOriginalPoints,
                                                boolean createPayment, boolean returnSecondItem) throws Exception {
        long merchant = nextMerchantId();
        long customer = ids.nextId();
        long warehouse = ids.nextId();
        long firstSku = ids.nextId();
        long secondSku = ids.nextId();
        long coupon = ids.nextId();
        String phone = "139" + String.format("%08d", customer % 100_000_000);
        String payNo = "%020d".formatted(ids.nextId());
        String subMchid = "receipt-" + merchant;
        createdMerchants.add(merchant);
        createdCustomers.add(customer);
        String code = shopCode(merchant);
        String ownerToken = merchantToken(merchant);

        long[] holder = new long[5]; // member, pay, shop, firstItem, secondItem
        MerchantContext.runAs(merchant, () -> rcTx.executeWithoutResult(tx -> {
            jdbc.sql("""
                    INSERT INTO auth_customer (id, phone, nickname, status, deleted, created_at, updated_at)
                    VALUES (?, ?, '确认收货测试', 'ACTIVE', 0, NOW(3), NOW(3))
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

            List<ShipmentItemCmd> deliveryItems = new ArrayList<>();
            deliveryItems.add(new ShipmentItemCmd(firstItemId, firstQty));
            if (secondQty > 0) {
                deliveryItems.add(new ShipmentItemCmd(secondItemId, secondQty));
            }
            shipments.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                    .shopOrderId(shop.getId()).companyCode("SF").waybillNo("DEL-" + shop.getId())
                    .shippedBy(1L).items(deliveryItems).build());
            jdbc.sql("UPDATE ord_order SET status = 'SHIPPED' WHERE merchant_id = ?").param(merchant).update();

            holder[0] = member;
            holder[1] = pay.getId();
            holder[2] = shop.getId();
            holder[3] = firstItemId;
            holder[4] = secondItemId;
        }));

        long targetItem = returnSecondItem ? holder[4] : holder[3];
        // 通过真实顾客提交接口 + 商户同意审核 + 顾客寄回登记，完整推进到 PENDING_RECEIVE。
        String customerToken = "Bearer " + tokens.issue(LoginUser.customer(customer));
        String submitPayload = json.writeValueAsString(Map.of(
                "shopOrderId", Long.toString(holder[2]),
                "type", "RETURN_REFUND",
                "items", List.of(Map.of("itemOrderId", Long.toString(targetItem), "quantity", 1)),
                "reason", "退货验货"));
        var submitRsp = postJson("/api/mall/v1/" + code + "/after-sales", customerToken, key(), submitPayload);
        assertCode(submitRsp, 0);
        long saleId = Long.parseLong(json.readTree(submitRsp.body()).at("/data/id").asString());

        var approveRsp = postJson("/api/merchant/v1/after-sales/" + saleId + "/approve", ownerToken, key(),
                json.writeValueAsString(Map.of("returnAddress", "上海市浦东新区售后仓 1 号")));
        assertCode(approveRsp, 0);

        var returnReq = new ReturnShipmentReqDTO();
        returnReq.setCompanyCode("SF");
        returnReq.setWaybillNo("RET-" + saleId);
        returnShipments.register(code, customer, saleId, returnReq);
        assertThat(afterSaleStatus(saleId)).isEqualTo("PENDING_RECEIVE");

        return new Fixture(merchant, ownerToken, customer, holder[0], warehouse, firstSku, secondSku, coupon,
                holder[1], holder[2], holder[3], holder[4], saleId, payNo, subMchid);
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

    private HttpResponse<String> postConfirmReceipt(long afterSaleId, String token, String idempotencyKey)
            throws Exception {
        return postJson("/api/merchant/v1/after-sales/" + afterSaleId + "/confirm-receipt",
                token, idempotencyKey, "");
    }

    private HttpResponse<String> postJson(String path, String token, String idempotencyKey, String body)
            throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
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

    private List<String> auditTypes(long shopOrderId) {
        return jdbc.sql("SELECT operate_type FROM ord_order_operate_log WHERE order_id = ? ORDER BY id")
                .param(shopOrderId).query(String.class).list();
    }

    private static long nextMerchantId() {
        return ThreadLocalRandom.current().nextLong(10_000_000L, 99_000_000L);
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private record Fixture(long merchant, String ownerToken, long customer, long member, long warehouse,
                           long firstSku, long secondSku, long coupon, long pay, long shop,
                           long firstItem, long secondItem, long sale, String payNo, String subMchid) {
    }
}
