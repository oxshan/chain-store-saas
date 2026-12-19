package com.chainstore.qa;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.app.ChainStoreApplication;
import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.notification.event.SmsNotificationEvent;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.inventory.api.InventoryErrorCode;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.event.OrderPaidEvent;
import com.chainstore.order.service.OrderPaidFulfillmentService;
import com.chainstore.order.service.OrderPaidPointsService;
import com.chainstore.order.service.OrderTimerScanService;
import com.chainstore.order.service.OrderUnpaidTimeoutService;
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
import com.chainstore.payment.internal.wechat.SubMerchantRegistrar;
import com.chainstore.store.api.StoreErrorCode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * V1 第一期联调验收（Issue #38）后端端到端集成测试：覆盖场景 5、6、8、9。
 *
 * <p>所有请求经真实随机端口 HTTP（{@link HttpClient}）与真实 MySQL 8.4 / Redis 7.4（Testcontainers）执行。
 */
@Tag("integration")
@SpringBootTest(classes = ChainStoreApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(V1AcceptanceBackendIntegrationTest.QaPaymentChannelConfig.class)
@TestPropertySource(properties = {
        "chainstore.payment.wechat.base-url=http://localhost:8091",
        "chainstore.payment.wechat.mock-sub-merchant=true"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Timeout(120)
class V1AcceptanceBackendIntegrationTest extends IntegrationTest {

    private static final AtomicLong SEQ = new AtomicLong(
            ThreadLocalRandom.current().nextLong(80_000_000L, 95_000_000L) * 1000);

    @TestConfiguration(proxyBeanMethods = false)
    static class QaPaymentChannelConfig {

        @Bean
        QaStubPaymentChannel qaStubPaymentChannel() {
            return new QaStubPaymentChannel();
        }

        @Bean
        @Primary
        QaRecordingSubMerchantRegistrar qaRecordingSubMerchantRegistrar() {
            return new QaRecordingSubMerchantRegistrar();
        }
    }

    static class QaRecordingSubMerchantRegistrar implements SubMerchantRegistrar {
        final List<String> registered = new CopyOnWriteArrayList<>();

        @Override
        public void ensureRegistered(String subMchid, String name) {
            registered.add(subMchid + "|" + name);
        }

        void reset() {
            registered.clear();
        }
    }

    static class QaStubPaymentChannel implements PaymentChannel {
        final Map<String, ChannelNotification> notificationsBySignature = new ConcurrentHashMap<>();
        final Map<String, ChannelRefundStatus> refundStatusByRefundNo = new ConcurrentHashMap<>();
        final Map<String, ChannelRefund> issuedRefunds = new ConcurrentHashMap<>();
        final List<RefundCommand> refundCommands = new CopyOnWriteArrayList<>();
        volatile ChannelRefundStatus defaultRefundStatus = ChannelRefundStatus.PROCESSING;

        void reset() {
            notificationsBySignature.clear();
            refundStatusByRefundNo.clear();
            issuedRefunds.clear();
            refundCommands.clear();
            defaultRefundStatus = ChannelRefundStatus.PROCESSING;
        }

        @Override
        public PrepayResult prepay(PrepayCommand command) {
            return new PrepayResult("http://localhost:8091/mock/cashier?out_trade_no=" + command.payNo(), null);
        }

        @Override
        public ChannelOrder queryOrder(String subMerchantId, String payNo) {
            throw new BizException(PaymentErrorCode.CHANNEL_ORDER_NOT_FOUND);
        }

        @Override
        public void closeOrder(String subMerchantId, String payNo) {
        }

        @Override
        public ChannelRefund refund(RefundCommand command) {
            refundCommands.add(command);
            ChannelRefundStatus status = refundStatusByRefundNo.getOrDefault(command.refundNo(), defaultRefundStatus);
            LocalDateTime refundedAt = status == ChannelRefundStatus.SUCCESS ? LocalDateTime.of(2026, 12, 19, 10, 0) : null;
            ChannelRefund result = new ChannelRefund(
                    command.subMerchantId(),
                    command.payNo(),
                    command.refundNo(),
                    "WX_REF_" + command.refundNo(),
                    "WX_TRD_" + command.payNo(),
                    status,
                    command.refundAmount(),
                    command.totalAmount(),
                    refundedAt);
            issuedRefunds.put(command.refundNo(), result);
            return result;
        }

        @Override
        public ChannelRefund queryRefund(String subMerchantId, String refundNo) {
            ChannelRefund existing = issuedRefunds.get(refundNo);
            if (existing == null) {
                throw new BizException(PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND);
            }
            return existing;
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

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired Clock clock;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired QaStubPaymentChannel stubChannel;
    @Autowired QaRecordingSubMerchantRegistrar registrar;
    @Autowired OrderTimerScanService orderTimerScanService;
    @Autowired OrderUnpaidTimeoutService orderUnpaidTimeoutService;
    @Autowired OrderPaidPointsService orderPaidPointsService;
    @Autowired OrderPaidFulfillmentService orderPaidFulfillmentService;
    @Autowired PickupCodeApi pickupCodeApi;

    private HttpClient http;
    private final List<Long> createdMerchants = new ArrayList<>();
    private final List<Long> createdCustomers = new ArrayList<>();
    private final List<Long> createdPlans = new ArrayList<>();
    private final List<String> createdNotifyIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        stubChannel.reset();
        registrar.reset();
        createdMerchants.clear();
        createdCustomers.clear();
        createdPlans.clear();
        createdNotifyIds.clear();
    }

    @AfterEach
    void tearDown() {
        if (http != null) {
            http.close();
        }
        for (String notifyId : createdNotifyIds) {
            jdbc.sql("DELETE FROM pay_notify_log WHERE notification_id = ?").param(notifyId).update();
        }
        for (long m : createdMerchants) {
            for (String table : List.of(
                    "sys_mq_outbox", "sys_audit_log",
                    "ord_order_operate_log", "ord_order_address", "ord_after_sale_item", "ord_after_sale",
                    "ord_cart_item", "ord_item_snapshot",
                    "pay_refund", "pay_payment",
                    "ful_shipment_trace", "ful_shipment_item", "ful_shipment", "ful_pickup_code",
                    "ful_freight_rule", "ful_freight_template",
                    "inv_stock_ledger", "inv_sku_stock",
                    "mbr_points_ledger", "mbr_member",
                    "mkt_member_coupon", "mkt_coupon_template", "mkt_full_reduction",
                    "prd_option", "prd_sku", "prd_product", "prd_category",
                    "store_pickup_slot_reservation", "store_pickup_slot_booking", "store_pickup_slot_rule",
                    "store_branch_relation", "store_location",
                    "auth_staff_location_relation", "auth_merchant_staff",
                    "plat_merchant_setting")) {
                jdbc.sql("DELETE FROM " + table + " WHERE merchant_id = ?").param(m).update();
            }
            jdbc.sql("DELETE FROM ord_order WHERE merchant_id = ? AND level = 'ITEM'").param(m).update();
            jdbc.sql("DELETE FROM ord_order WHERE merchant_id = ? AND level = 'SHOP'").param(m).update();
            jdbc.sql("DELETE FROM ord_order WHERE merchant_id = ? AND level = 'PAY'").param(m).update();
            jdbc.sql("DELETE FROM plat_merchant WHERE id = ?").param(m).update();
        }
        for (long c : createdCustomers) {
            jdbc.sql("DELETE FROM auth_customer_address WHERE customer_id = ?").param(c).update();
            jdbc.sql("DELETE FROM auth_customer WHERE id = ?").param(c).update();
        }
        for (long p : createdPlans) {
            jdbc.sql("DELETE FROM plat_plan WHERE id = ?").param(p).update();
        }
    }

    // =========================================================================
    // 场景 5：优惠叠加计价（满减 + 券 + 积分 + 运费）与金额一致性 + 售后部分/整单退款试算
    // =========================================================================

    @Test
    void scenario5_stackedDiscountsAndAfterSalePreviewAmountConsistency() throws Exception {
        long merchant = newMerchant("PER_STORE", true, true);
        String shop = shopCodeOf(merchant);
        long store = newStore(merchant, "静安烘焙总店", true);
        long category = newCategory(merchant, "蛋糕甜品");

        // 两款非整除单价商品，检验复杂分摊下的分毫不差：
        // SKU1: 门店价 103 分 × 3 件 = 309 分；SKU2: 门店价 197 分 × 2 件 = 394 分；商品小计 = 703 分（共 5 件）
        long freightId = newFreightTemplate(merchant, "310000", 1, 120, 1, 30); // 首件 120 + 续 4 件 × 30 = 240 分
        ProductIds prod1 = newPerStoreProduct(merchant, store, category, freightId, "草莓千层", "BOTH", 103, 10);
        ProductIds prod2 = newPerStoreProduct(merchant, store, category, freightId, "抹茶巴斯克", "BOTH", 197, 10);

        // 满减：满 300 减 15；优惠券：满 200 减 25；积分：余额 500，请求抵扣 37 分（100 积分=1 元，1 分=1 积分）
        newFullReduction(merchant, 300, 15);
        CustomerSession buyer = newCustomer(merchant, 500);
        long couponId = newCoupon(merchant, buyer.customerId(), buyer.memberId(), 200, 25);

        // 1. 真实 HTTP 加购两款商品（qty=3 与 qty=2）并新增收货地址
        String cartItem1 = addCartItem(shop, buyer.bearer(), store, prod1.hqSkuId(), 3);
        String cartItem2 = addCartItem(shop, buyer.bearer(), store, prod2.hqSkuId(), 2);
        String addressId = createAddress(shop, buyer.bearer(), "310000", "310100", "310106");

        // 2. 真实 HTTP 订单结算预览（满减 15 + 券 25 + 积分 37 + 运费 240）
        // goodsAmount = 703, promotionAmount = 40, pointsAmount = 37, freightAmount = 240 -> payAmount = 866
        String previewBody = """
                {
                  "storeId":"%d",
                  "cartItemIds":["%s","%s"],
                  "fulfillmentType":"EXPRESS",
                  "provinceCode":"310000",
                  "memberCouponId":"%d",
                  "requestedPoints":37
                }
                """.formatted(store, cartItem1, cartItem2, couponId);
        JsonNode preview = postMallOk(shop, "/orders/preview", buyer.bearer(), null, previewBody);
        JsonNode totals = preview.get("totals");
        assertThat(totals.get("goodsAmount").asLong()).isEqualTo(703L);
        assertThat(totals.get("fullReductionAmount").asLong()).isEqualTo(15L);
        assertThat(totals.get("couponAmount").asLong()).isEqualTo(25L);
        assertThat(totals.get("promotionAmount").asLong()).isEqualTo(40L);
        assertThat(totals.get("pointsUsed").asInt()).isEqualTo(37);
        assertThat(totals.get("pointsAmount").asLong()).isEqualTo(37L);
        assertThat(totals.get("freightAmount").asLong()).isEqualTo(240L);
        assertThat(totals.get("payAmount").asLong()).isEqualTo(866L);
        assertThat(totals.get("goodsAmount").asLong()
                - totals.get("promotionAmount").asLong()
                - totals.get("pointsAmount").asLong()
                + totals.get("freightAmount").asLong())
                .isEqualTo(totals.get("payAmount").asLong());

        // 明细行分摊总和与 totals 严格守恒
        JsonNode previewItems = preview.get("items");
        assertThat(previewItems.size()).isEqualTo(2);
        long sumGoods = 0, sumFull = 0, sumCoupon = 0, sumPromo = 0, sumPointsAmt = 0, sumItemPay = 0;
        int sumPointsUsed = 0;
        for (JsonNode item : previewItems) {
            JsonNode a = item.get("amounts");
            assertThat(a.get("fullReductionAmount").asLong() + a.get("couponAmount").asLong())
                    .isEqualTo(a.get("promotionAmount").asLong());
            assertThat(a.get("goodsAmount").asLong() - a.get("promotionAmount").asLong() - a.get("pointsAmount").asLong())
                    .isEqualTo(a.get("payAmount").asLong());
            sumGoods += a.get("goodsAmount").asLong();
            sumFull += a.get("fullReductionAmount").asLong();
            sumCoupon += a.get("couponAmount").asLong();
            sumPromo += a.get("promotionAmount").asLong();
            sumPointsUsed += a.get("pointsUsed").asInt();
            sumPointsAmt += a.get("pointsAmount").asLong();
            sumItemPay += a.get("payAmount").asLong();
        }
        assertThat(sumGoods).isEqualTo(703L);
        assertThat(sumFull).isEqualTo(15L);
        assertThat(sumCoupon).isEqualTo(25L);
        assertThat(sumPromo).isEqualTo(40L);
        assertThat(sumPointsUsed).isEqualTo(37);
        assertThat(sumPointsAmt).isEqualTo(37L);
        assertThat(sumItemPay + totals.get("freightAmount").asLong()).isEqualTo(866L);

        // 3. 真实 HTTP 提交订单
        String createBody = """
                {
                  "storeId":"%d",
                  "cartItemIds":["%s","%s"],
                  "fulfillmentType":"EXPRESS",
                  "addressId":"%s",
                  "memberCouponId":"%d",
                  "requestedPoints":37,
                  "buyerRemark":"多商品叠加计价验收"
                }
                """.formatted(store, cartItem1, cartItem2, addressId, couponId);
        JsonNode created = postMallOk(shop, "/orders", buyer.bearer(), key(), createBody);
        long payOrderId = Long.parseLong(created.get("payOrderId").asString());
        long shopOrderId = Long.parseLong(created.get("shopOrderId").asString());
        assertThat(created.get("status").asString()).isEqualTo("CREATED");
        assertThat(created.get("payAmount").asLong()).isEqualTo(866L);

        // 4. 真实 HTTP 发起支付 + 微信支付成功回调
        String payNo = createPayment(shop, buyer.bearer(), payOrderId);
        sendPaymentSuccessCallback(merchant, shop, payNo, 866L);

        // 校验落库三级订单（PAY / SHOP / ITEM）金额与预览分毫不差
        Map<String, Object> payRow = jdbc.sql("""
                SELECT goods_amount, promotion_amount, points_used, points_amount, freight_amount, pay_amount, status
                FROM ord_order WHERE merchant_id = ? AND id = ? AND level = 'PAY'
                """).params(merchant, payOrderId).query().singleRow();
        Map<String, Object> shopRow = jdbc.sql("""
                SELECT goods_amount, promotion_amount, points_used, points_amount, freight_amount, pay_amount, status
                FROM ord_order WHERE merchant_id = ? AND id = ? AND level = 'SHOP'
                """).params(merchant, shopOrderId).query().singleRow();
        for (Map<String, Object> row : List.of(payRow, shopRow)) {
            assertThat(row.get("status")).isEqualTo("PAID");
            assertThat(((Number) row.get("goods_amount")).longValue()).isEqualTo(703L);
            assertThat(((Number) row.get("promotion_amount")).longValue()).isEqualTo(40L);
            assertThat(((Number) row.get("points_used")).intValue()).isEqualTo(37);
            assertThat(((Number) row.get("points_amount")).longValue()).isEqualTo(37L);
            assertThat(((Number) row.get("freight_amount")).longValue()).isEqualTo(240L);
            assertThat(((Number) row.get("pay_amount")).longValue()).isEqualTo(866L);
        }

        List<Map<String, Object>> itemRows = jdbc.sql("""
                SELECT id, sku_id, quantity, goods_amount, promotion_amount, points_used, points_amount, pay_amount
                FROM ord_order WHERE merchant_id = ? AND parent_order_id = ? AND level = 'ITEM' ORDER BY id ASC
                """).params(merchant, shopOrderId).query().listOfRows();
        assertThat(itemRows).hasSize(2);
        long dbItemGoods = 0, dbItemPromo = 0, dbItemPtsAmt = 0, dbItemPay = 0;
        int dbItemPtsUsed = 0;
        for (int i = 0; i < 2; i++) {
            Map<String, Object> dbRow = itemRows.get(i);
            JsonNode expected = previewItems.get(i).get("amounts");
            assertThat(((Number) dbRow.get("goods_amount")).longValue()).isEqualTo(expected.get("goodsAmount").asLong());
            assertThat(((Number) dbRow.get("promotion_amount")).longValue()).isEqualTo(expected.get("promotionAmount").asLong());
            assertThat(((Number) dbRow.get("points_used")).intValue()).isEqualTo(expected.get("pointsUsed").asInt());
            assertThat(((Number) dbRow.get("points_amount")).longValue()).isEqualTo(expected.get("pointsAmount").asLong());
            assertThat(((Number) dbRow.get("pay_amount")).longValue()).isEqualTo(expected.get("payAmount").asLong());
            dbItemGoods += ((Number) dbRow.get("goods_amount")).longValue();
            dbItemPromo += ((Number) dbRow.get("promotion_amount")).longValue();
            dbItemPtsUsed += ((Number) dbRow.get("points_used")).intValue();
            dbItemPtsAmt += ((Number) dbRow.get("points_amount")).longValue();
            dbItemPay += ((Number) dbRow.get("pay_amount")).longValue();
        }
        assertThat(dbItemGoods).isEqualTo(703L);
        assertThat(dbItemPromo).isEqualTo(40L);
        assertThat(dbItemPtsUsed).isEqualTo(37);
        assertThat(dbItemPtsAmt).isEqualTo(37L);
        assertThat(dbItemPay + 240L).isEqualTo(866L);

        // 5. 真实 HTTP 查询 C 端订单详情与商户端订单详情，核对全部金额与明细
        JsonNode mallDetail = getOk("/api/mall/v1/" + shop + "/orders/" + shopOrderId, buyer.bearer());
        JsonNode merchantDetail = getOk("/api/merchant/v1/orders/" + shopOrderId, merchantToken(merchant));
        for (JsonNode detail : List.of(mallDetail, merchantDetail)) {
            assertThat(detail.get("status").asString()).isEqualTo("PAID");
            assertThat(detail.get("goodsAmount").asLong()).isEqualTo(703L);
            assertThat(detail.get("promotionAmount").asLong()).isEqualTo(40L);
            assertThat(detail.get("pointsUsed").asInt()).isEqualTo(37);
            assertThat(detail.get("pointsAmount").asLong()).isEqualTo(37L);
            assertThat(detail.get("freightAmount").asLong()).isEqualTo(240L);
            assertThat(detail.get("payAmount").asLong()).isEqualTo(866L);
            assertThat(detail.at("/promotionSummary/fullReductionAmount").asLong()).isEqualTo(15L);
            assertThat(detail.at("/promotionSummary/couponAmount").asLong()).isEqualTo(25L);
            assertThat(detail.get("items").size()).isEqualTo(2);
            long detailItemPaySum = detail.at("/items/0/payAmount").asLong() + detail.at("/items/1/payAmount").asLong();
            assertThat(detailItemPaySum + detail.get("freightAmount").asLong()).isEqualTo(866L);
        }

        // 6. 真实 HTTP 售后部分退款 & 多行退款 & 整单退款试算，验证分摊金额与积分无舍入误差
        long item1Id = ((Number) itemRows.get(0).get("id")).longValue();
        long item2Id = ((Number) itemRows.get(1).get("id")).longValue();
        long item1Pay = ((Number) itemRows.get(0).get("pay_amount")).longValue();
        int item1Pts = ((Number) itemRows.get(0).get("points_used")).intValue();

        // 6a. 单行部分退（SKU1 退 1 件 vs 退 3 件全行）
        JsonNode part1 = postMallOk(shop, "/after-sales/preview", buyer.bearer(), null, """
                {"shopOrderId":"%d","type":"REFUND_ONLY","items":[{"itemOrderId":"%d","quantity":1}]}
                """.formatted(shopOrderId, item1Id));
        assertThat(part1.get("freightAmount").asLong()).isZero();
        assertThat(part1.get("refundAmount").asLong()).isEqualTo(part1.at("/items/0/refundAmount").asLong());
        assertThat(part1.get("refundPoints").asInt()).isEqualTo(part1.at("/items/0/refundPoints").asInt());

        JsonNode fullLine1 = postMallOk(shop, "/after-sales/preview", buyer.bearer(), null, """
                {"shopOrderId":"%d","type":"REFUND_ONLY","items":[{"itemOrderId":"%d","quantity":3}]}
                """.formatted(shopOrderId, item1Id));
        assertThat(fullLine1.get("freightAmount").asLong()).isZero();
        assertThat(fullLine1.get("refundAmount").asLong()).isEqualTo(item1Pay);
        assertThat(fullLine1.get("refundPoints").asInt()).isEqualTo(item1Pts);

        // 6b. 多行部分退（SKU1 退 1 件 + SKU2 退 1 件，未退完不退运费）
        JsonNode multiPartial = postMallOk(shop, "/after-sales/preview", buyer.bearer(), null, """
                {"shopOrderId":"%d","type":"REFUND_ONLY","items":[
                  {"itemOrderId":"%d","quantity":1},
                  {"itemOrderId":"%d","quantity":1}
                ]}
                """.formatted(shopOrderId, item1Id, item2Id));
        assertThat(multiPartial.get("freightAmount").asLong()).isZero();
        assertThat(multiPartial.at("/items/0/refundAmount").asLong() + multiPartial.at("/items/1/refundAmount").asLong())
                .isEqualTo(multiPartial.get("refundAmount").asLong());
        assertThat(multiPartial.at("/items/0/refundPoints").asInt() + multiPartial.at("/items/1/refundPoints").asInt())
                .isEqualTo(multiPartial.get("refundPoints").asInt());

        // 6c. 整单全退试算（退全量 5 件 -> 退全额 866 分含运费 240 分，退全部 37 抵扣积分）
        JsonNode fullOrderPreview = postMallOk(shop, "/after-sales/preview", buyer.bearer(), null, """
                {"shopOrderId":"%d","type":"REFUND_ONLY","items":[
                  {"itemOrderId":"%d","quantity":3},
                  {"itemOrderId":"%d","quantity":2}
                ]}
                """.formatted(shopOrderId, item1Id, item2Id));
        assertThat(fullOrderPreview.get("freightAmount").asLong()).isEqualTo(240L);
        assertThat(fullOrderPreview.get("refundAmount").asLong()).isEqualTo(866L);
        assertThat(fullOrderPreview.get("refundPoints").asInt()).isEqualTo(37);
        assertThat(fullOrderPreview.at("/items/0/refundAmount").asLong()
                + fullOrderPreview.at("/items/1/refundAmount").asLong()
                + fullOrderPreview.get("freightAmount").asLong())
                .isEqualTo(866L);
        assertThat(fullOrderPreview.at("/items/0/refundPoints").asInt()
                + fullOrderPreview.at("/items/1/refundPoints").asInt())
                .isEqualTo(37);

        // 6d. 分次退款尾项补差守恒：先落库并结算 SKU1 的 1 件部分退款，再试算剩余 4 件，确认合计分毫不差
        dispatchOrderPaidEvents(merchant, payOrderId);
        stubChannel.defaultRefundStatus = ChannelRefundStatus.SUCCESS;
        JsonNode firstRefund = postMallOk(shop, "/after-sales", buyer.bearer(), key(), """
                {"shopOrderId":"%d","type":"REFUND_ONLY","items":[{"itemOrderId":"%d","quantity":1}],"reason":"部分退1件"}
                """.formatted(shopOrderId, item1Id));
        assertThat(firstRefund.get("status").asString()).isEqualTo("REFUNDED");
        long firstAmt = firstRefund.get("refundAmount").asLong();
        int firstPts = firstRefund.get("refundPoints").asInt();
        assertThat(firstAmt).isEqualTo(part1.get("refundAmount").asLong());
        assertThat(firstPts).isEqualTo(part1.get("refundPoints").asInt());

        JsonNode remainderPreview = postMallOk(shop, "/after-sales/preview", buyer.bearer(), null, """
                {"shopOrderId":"%d","type":"REFUND_ONLY","items":[
                  {"itemOrderId":"%d","quantity":2},
                  {"itemOrderId":"%d","quantity":2}
                ]}
                """.formatted(shopOrderId, item1Id, item2Id));
        assertThat(remainderPreview.get("freightAmount").asLong()).isEqualTo(240L);
        assertThat(firstAmt + remainderPreview.get("refundAmount").asLong()).isEqualTo(866L);
        assertThat(firstPts + remainderPreview.get("refundPoints").asInt()).isEqualTo(37);
    }

    // =========================================================================
    // 场景 6：超时未支付取消、库存 / 券 / 积分 / 自提时段全量回退与二次复用
    // =========================================================================

    @Test
    void scenario6_unpaidTimeoutCancelReleasesAllResourcesAndAllowsReuse() throws Exception {
        long merchant = newMerchant("PER_STORE", true, true);
        String shop = shopCodeOf(merchant);
        long store = newStore(merchant, "徐汇自提店", true);
        LocalDate pickupDate = LocalDate.now(clock).plusDays(2);
        newPickupSlotRule(merchant, store, "10:00", "12:00", 60, 1);

        long category = newCategory(merchant, "鲜奶蛋糕");
        ProductIds prod = newPerStoreProduct(merchant, store, category, null, "蓝莓芝士", "PICKUP_ONLY", 100, 3);
        CustomerSession buyer = newCustomer(merchant, 200);
        long couponId = newCoupon(merchant, buyer.customerId(), buyer.memberId(), 100, 20);

        // 1. 真实 HTTP 创建同时占用「库存 2 件 + 优惠券 + 30 积分 + 容量为 1 的自提时段」的待支付订单
        String cartId = addCartItem(shop, buyer.bearer(), store, prod.hqSkuId(), 2);
        String pickupCreateBody = """
                {
                  "storeId":"%d",
                  "cartItemIds":["%s"],
                  "fulfillmentType":"PICKUP",
                  "pickupDate":"%s",
                  "pickupSlotStart":"10:00",
                  "pickupSlotEnd":"11:00",
                  "memberCouponId":"%d",
                  "requestedPoints":30
                }
                """.formatted(store, cartId, pickupDate, couponId);
        JsonNode created = postMallOk(shop, "/orders", buyer.bearer(), key(), pickupCreateBody);
        long payOrderId = Long.parseLong(created.get("payOrderId").asString());
        long shopOrderId = Long.parseLong(created.get("shopOrderId").asString());
        String shopOrderNo = created.get("shopOrderNo").asString();
        assertThat(created.get("status").asString()).isEqualTo("CREATED");
        assertThat(created.get("payAmount").asLong()).isEqualTo(150L); // 200 - 20 - 30

        // 验证 4 类资源均已精确占用
        assertThat(stockAvailable(merchant, store, prod.branchSkuId())).isEqualTo(1);
        assertThat(couponStatus(couponId)).isEqualTo("LOCKED");
        assertThat(pointsBalance(buyer.memberId())).isEqualTo(170);
        assertThat(slotBooked(merchant, store, pickupDate, "10:00")).isEqualTo(1);

        // 未到期前触发超时扫描不得误关单；此时复用同自提时段或同券应被拒绝
        orderTimerScanService.scanUnpaidTimeoutOrders();
        assertThat(getOk("/api/mall/v1/" + shop + "/orders/" + shopOrderId, buyer.bearer()).get("status").asString())
                .isEqualTo("CREATED");
        postMallExpectCode(shop, "/orders", buyer.bearer(), key(), """
                {
                  "storeId":"%d","items":[{"hqSkuId":"%d","qty":1}],"fulfillmentType":"PICKUP",
                  "pickupDate":"%s","pickupSlotStart":"10:00","pickupSlotEnd":"11:00"
                }
                """.formatted(store, prod.hqSkuId(), pickupDate), StoreErrorCode.PICKUP_SLOT_FULL.code());

        // 2. 模拟支付超时到期，触发真实超时关单扫描服务（OrderTimerScanService）
        LocalDateTime pastDeadline = LocalDateTime.now(clock).minusDays(30);
        jdbc.sql("UPDATE ord_order SET expired_at = ? WHERE merchant_id = ? AND id IN (?, ?)")
                .params(pastDeadline, merchant, payOrderId, shopOrderId).update();
        int canceledCount = orderTimerScanService.scanUnpaidTimeoutOrders();
        assertThat(canceledCount).isGreaterThanOrEqualTo(1);

        // 3. 严格校验订单状态与全部 4 类资源及流水精确回退
        JsonNode canceledDetail = getOk("/api/mall/v1/" + shop + "/orders/" + shopOrderId, buyer.bearer());
        assertThat(canceledDetail.get("status").asString()).isEqualTo("CANCELED");
        assertThat(canceledDetail.get("cancelReason").asString()).isEqualTo("TIMEOUT");
        assertThat(jdbc.sql("SELECT level FROM ord_order WHERE merchant_id = ? AND status = 'CANCELED' AND cancel_reason = 'TIMEOUT'")
                .param(merchant).query(String.class).list()).containsExactlyInAnyOrder("PAY", "SHOP", "ITEM");

        // 3a. 库存与库存流水
        assertThat(stockAvailable(merchant, store, prod.branchSkuId())).isEqualTo(3);
        assertThat(jdbc.sql("""
                SELECT CONCAT(biz_type, ':', change_qty) FROM inv_stock_ledger
                WHERE merchant_id = ? AND location_id = ? AND sku_id = ? AND biz_no = ?
                """).params(merchant, store, prod.branchSkuId(), shopOrderNo).query(String.class).list())
                .containsExactlyInAnyOrder("ORDER_DEDUCT:-2", "ORDER_CANCEL_RETURN:2");

        // 3b. 优惠券恢复 UNUSED 且解绑订单
        var couponRow = jdbc.sql("SELECT status, shop_order_id FROM mkt_member_coupon WHERE id = ?")
                .param(couponId).query().singleRow();
        assertThat(couponRow.get("status")).isEqualTo("UNUSED");
        assertThat(couponRow.get("shop_order_id")).isNull();

        // 3c. 积分退回且流水一致
        assertThat(pointsBalance(buyer.memberId())).isEqualTo(200);
        assertThat(jdbc.sql("""
                SELECT CONCAT(biz_type, ':', change_points) FROM mbr_points_ledger
                WHERE merchant_id = ? AND member_id = ? AND biz_no = ?
                """).params(merchant, buyer.memberId(), shopOrderNo).query(String.class).list())
                .containsExactlyInAnyOrder("USE:-30", "USE_RETURN:30");

        // 3d. 自提时段释放且查询接口剩余名额恢复为 1
        assertThat(slotBooked(merchant, store, pickupDate, "10:00")).isZero();
        assertThat(jdbc.sql("""
                SELECT status FROM store_pickup_slot_reservation WHERE merchant_id = ? AND biz_no = ?
                """).params(merchant, shopOrderNo).query(String.class).single()).isEqualTo("RELEASED");
        JsonNode slots = getOk("/api/mall/v1/" + shop + "/locations/" + store + "/pickup-slots?date=" + pickupDate, null);
        assertThat(slots.get(0).get("start").asString()).isEqualTo("10:00:00");
        assertThat(slots.get(0).get("remaining").asInt()).isEqualTo(1);

        // 重复触发超时取消严格幂等，不重复回补
        orderUnpaidTimeoutService.handleUnpaidTimeout(merchant, payOrderId);
        assertThat(stockAvailable(merchant, store, prod.branchSkuId())).isEqualTo(3);
        assertThat(pointsBalance(buyer.memberId())).isEqualTo(200);

        // 4. 二次复用验证：用同一张券 + 同一个自提时段 + 恢复的库存与积分再次下单并完成支付核销
        JsonNode secondOrder = postMallOk(shop, "/orders", buyer.bearer(), key(), """
                {
                  "storeId":"%d",
                  "items":[{"hqSkuId":"%d","qty":2}],
                  "fulfillmentType":"PICKUP",
                  "pickupDate":"%s",
                  "pickupSlotStart":"10:00",
                  "pickupSlotEnd":"11:00",
                  "memberCouponId":"%d",
                  "requestedPoints":30
                }
                """.formatted(store, prod.hqSkuId(), pickupDate, couponId));
        long secondPayId = Long.parseLong(secondOrder.get("payOrderId").asString());
        long secondShopId = Long.parseLong(secondOrder.get("shopOrderId").asString());
        assertThat(secondOrder.get("status").asString()).isEqualTo("CREATED");
        assertThat(secondOrder.get("payAmount").asLong()).isEqualTo(150L);

        String secondPayNo = createPayment(shop, buyer.bearer(), secondPayId);
        sendPaymentSuccessCallback(merchant, shop, secondPayNo, 150L);

        var reusedCoupon = jdbc.sql("SELECT status, shop_order_id FROM mkt_member_coupon WHERE id = ?")
                .param(couponId).query().singleRow();
        assertThat(reusedCoupon.get("status")).isEqualTo("USED");
        assertThat(((Number) reusedCoupon.get("shop_order_id")).longValue()).isEqualTo(secondShopId);
        assertThat(slotBooked(merchant, store, pickupDate, "10:00")).isEqualTo(1);
    }

    // =========================================================================
    // 场景 8a：多商户隔离（商户后台全模块 + C 端跨店铺访问）
    // =========================================================================

    @Test
    void scenario8a_crossMerchantIsolationAcrossMerchantAndMallEndpoints() throws Exception {
        long merchantA = newMerchant("PER_STORE", true, true);
        long merchantB = newMerchant("PER_STORE", true, true);
        String shopA = shopCodeOf(merchantA);
        String shopB = shopCodeOf(merchantB);

        long storeA = newStore(merchantA, "A商门店", true);
        long storeB = newStore(merchantB, "B商门店", true);
        long catA = newCategory(merchantA, "A商分类");
        ProductIds prodA = newPerStoreProduct(merchantA, storeA, catA, null, "A商蛋糕", "PICKUP_ONLY", 200, 10);
        LocalDate date = LocalDate.now(clock).plusDays(2);
        newPickupSlotRule(merchantA, storeA, "10:00", "12:00", 60, 5);

        CustomerSession buyerA = newCustomer(merchantA, 0);
        JsonNode orderA = postMallOk(shopA, "/orders", buyerA.bearer(), key(), """
                {"storeId":"%d","items":[{"hqSkuId":"%d","qty":1}],"fulfillmentType":"PICKUP",
                 "pickupDate":"%s","pickupSlotStart":"10:00","pickupSlotEnd":"11:00"}
                """.formatted(storeA, prodA.hqSkuId(), date));
        long payA = Long.parseLong(orderA.get("payOrderId").asString());
        long shopOrderA = Long.parseLong(orderA.get("shopOrderId").asString());
        String payNoA = createPayment(shopA, buyerA.bearer(), payA);
        sendPaymentSuccessCallback(merchantA, shopA, payNoA, 200L);
        dispatchOrderPaidEvents(merchantA, payA);

        long itemA = jdbc.sql("SELECT id FROM ord_order WHERE merchant_id = ? AND parent_order_id = ? AND level = 'ITEM'")
                .params(merchantA, shopOrderA).query(Long.class).single();
        stubChannel.defaultRefundStatus = ChannelRefundStatus.PROCESSING;
        JsonNode afterSaleA = postMallOk(shopA, "/after-sales", buyerA.bearer(), key(), """
                {"shopOrderId":"%d","type":"REFUND_ONLY","items":[{"itemOrderId":"%d","quantity":1}],"reason":"测试隔离"}
                """.formatted(shopOrderA, itemA));
        long afterSaleIdA = Long.parseLong(afterSaleA.get("id").asString());

        String ownerB = merchantToken(merchantB);

        // 1. 商户 B 访问商户 A 订单：列表为空、详情 163001、备注 163001
        assertThat(getOk("/api/merchant/v1/orders?merchantId=" + merchantA, ownerB).get("total").asLong()).isZero();
        getExpectCode("/api/merchant/v1/orders/" + shopOrderA, ownerB, OrderErrorCode.ORDER_NOT_FOUND.code());
        patchExpectCode("/api/merchant/v1/orders/" + shopOrderA + "/seller-remark", ownerB,
                "{\"sellerRemark\":\"跨商篡改\"}", OrderErrorCode.ORDER_NOT_FOUND.code());

        // 2. 商户 B 访问商户 A 售后：列表为空、详情 163001
        assertThat(getOk("/api/merchant/v1/after-sales?merchantId=" + merchantA, ownerB).get("total").asLong()).isZero();
        getExpectCode("/api/merchant/v1/after-sales/" + afterSaleIdA, ownerB, OrderErrorCode.ORDER_NOT_FOUND.code());

        // 3. 商户 B 访问商户 A 门店：列表仅含 storeB、详情/编辑均 133001
        JsonNode locationsB = getOk("/api/merchant/v1/locations", ownerB);
        assertThat(locationsB.size()).isEqualTo(1);
        assertThat(locationsB.get(0).get("id").asString()).isEqualTo(Long.toString(storeB));
        getExpectCode("/api/merchant/v1/locations/" + storeA, ownerB, StoreErrorCode.LOCATION_NOT_FOUND.code());
        putExpectCode("/api/merchant/v1/locations/" + storeA, ownerB,
                "{\"name\":\"篡改\",\"code\":\"S999\",\"pickupEnabled\":true}", StoreErrorCode.LOCATION_NOT_FOUND.code());

        // 4. 商户 B 访问商户 A 库存：列表与流水为空，调商户 A 门店库存被拒（非 0 且不改动 A 库存）
        assertThat(getOk("/api/merchant/v1/inventory/stocks", ownerB).get("total").asLong()).isZero();
        assertThat(getOk("/api/merchant/v1/inventory/ledgers", ownerB).get("total").asLong()).isZero();
        HttpResponse<String> crossAdjust = sendJson("POST", "/api/merchant/v1/inventory/stocks/adjust", ownerB, key(), """
                {"locationId":"%d","skuId":"%d","bizType":"MANUAL_IN","quantity":5,"reason":"跨商"}
                """.formatted(storeA, prodA.branchSkuId()));
        assertThat(crossAdjust.statusCode()).isEqualTo(200);
        assertThat(json.readTree(crossAdjust.body()).get("code").asInt()).isNotEqualTo(0);
        assertThat(stockAvailable(merchantA, storeA, prodA.branchSkuId())).isEqualTo(9);

        // 5. 商户 B 访问商户 A 商品：列表为空、详情 143001
        assertThat(getOk("/api/merchant/v1/hq-products", ownerB).get("total").asLong()).isZero();
        getExpectCode("/api/merchant/v1/hq-products/" + prodA.hqProductId(), ownerB, 143001);

        // 6. 商户 B 访问概况首页（含伪造 merchantId=A 与 locationId=storeA）：不泄露任何商户 A 数据
        JsonNode dashB = getOk("/api/merchant/v1/dashboard/overview?merchantId=" + merchantA, ownerB);
        assertThat(dashB.at("/today/orderCount").asLong()).isZero();
        assertThat(dashB.at("/pending/pendingPickupCount").asLong()).isZero();
        assertThat(dashB.get("storeOrders").size()).isEqualTo(1);
        assertThat(dashB.at("/storeOrders/0/locationId").asString()).isEqualTo(Long.toString(storeB));

        JsonNode dashBCrossLoc = getOk("/api/merchant/v1/dashboard/overview?locationId=" + storeA, ownerB);
        assertThat(dashBCrossLoc.at("/today/orderCount").asLong()).isZero();
        assertThat(dashBCrossLoc.get("storeOrders").size()).isZero();

        // 7. C 端顾客在店铺 B 访问店铺 A 的订单、售后详情及售后试算 -> 一律 163001
        getExpectCode("/api/mall/v1/" + shopB + "/orders/" + shopOrderA, buyerA.bearer(),
                OrderErrorCode.ORDER_NOT_FOUND.code());
        getExpectCode("/api/mall/v1/" + shopB + "/after-sales/" + afterSaleIdA, buyerA.bearer(),
                OrderErrorCode.ORDER_NOT_FOUND.code());
        postMallExpectCode(shopB, "/after-sales/preview", buyerA.bearer(), null, """
                {"shopOrderId":"%d","type":"REFUND_ONLY","items":[{"itemOrderId":"%d","quantity":1}]}
                """.formatted(shopOrderA, itemA), OrderErrorCode.ORDER_NOT_FOUND.code());
    }

    // =========================================================================
    // 场景 8b：店长权限边界（门店范围隔离 + 无权限接口 403）
    // =========================================================================

    @Test
    void scenario8b_storeManagerScopeAndPermissionBoundaries() throws Exception {
        long merchant = newMerchant("PER_STORE", true, true);
        String shop = shopCodeOf(merchant);
        long storeA = newStore(merchant, "静安一店", true);
        long storeB = newStore(merchant, "徐汇二店", true);
        long cat = newCategory(merchant, "常规甜品");
        ProductIds prodA = newPerStoreProduct(merchant, storeA, cat, null, "一店蛋糕", "PICKUP_ONLY", 100, 3);
        ProductIds prodB = newPerStoreProduct(merchant, storeB, cat, null, "二店蛋糕", "PICKUP_ONLY", 150, 3);
        jdbc.sql("UPDATE inv_sku_stock SET warn_threshold = 5 WHERE merchant_id = ?").param(merchant).update();

        LocalDate date = LocalDate.now(clock).plusDays(2);
        newPickupSlotRule(merchant, storeA, "10:00", "12:00", 60, 5);
        newPickupSlotRule(merchant, storeB, "10:00", "12:00", 60, 5);
        CustomerSession buyer = newCustomer(merchant, 0);

        // 分别在门店 A 与门店 B 各下 1 笔已支付订单，并为两笔订单各建 1 笔待审核售后
        long shopOrderA = createAndPayPickupOrder(merchant, shop, storeA, prodA.hqSkuId(), date, buyer, 100L);
        long shopOrderB = createAndPayPickupOrder(merchant, shop, storeB, prodB.hqSkuId(), date, buyer, 150L);
        long afterSaleA = seedPendingReviewAfterSale(merchant, shopOrderA, storeA);
        long afterSaleB = seedPendingReviewAfterSale(merchant, shopOrderB, storeB);

        // 构造绑定仅门店 A 的店长
        String managerA = staffToken(merchant, "STORE_MANAGER", storeA);

        // 1. 概况首页：仅见门店 A；传 locationId=storeB 时空交集全 0
        JsonNode dashA = getOk("/api/merchant/v1/dashboard/overview", managerA);
        assertThat(dashA.at("/today/orderCount").asLong()).isEqualTo(1L);
        assertThat(dashA.at("/today/paidAmount").asLong()).isEqualTo(100L);
        assertThat(dashA.at("/pending/pendingAfterSaleCount").asLong()).isEqualTo(1L);
        assertThat(dashA.at("/pending/stockWarningCount").asLong()).isEqualTo(1L);
        assertThat(dashA.get("storeOrders").size()).isEqualTo(1);
        assertThat(dashA.at("/storeOrders/0/locationId").asString()).isEqualTo(Long.toString(storeA));

        JsonNode dashDenied = getOk("/api/merchant/v1/dashboard/overview?locationId=" + storeB, managerA);
        assertThat(dashDenied.at("/today/orderCount").asLong()).isZero();
        assertThat(dashDenied.at("/pending/pendingAfterSaleCount").asLong()).isZero();
        assertThat(dashDenied.at("/pending/stockWarningCount").asLong()).isZero();
        assertThat(dashDenied.get("storeOrders").size()).isZero();

        // 2. 订单列表与详情：仅见门店 A；传 locationId=storeB 或查门店 B 订单详情返回 403
        JsonNode ordersA = getOk("/api/merchant/v1/orders", managerA);
        assertThat(ordersA.get("total").asLong()).isEqualTo(1L);
        assertThat(ordersA.at("/list/0/shopOrderId").asString()).isEqualTo(Long.toString(shopOrderA));
        assertThat(getRaw("/api/merchant/v1/orders?locationId=" + storeB, managerA).statusCode()).isEqualTo(403);
        assertThat(getRaw("/api/merchant/v1/orders/" + shopOrderB, managerA).statusCode()).isEqualTo(403);
        assertThat(getOk("/api/merchant/v1/orders/" + shopOrderA, managerA).get("shopOrderId").asString())
                .isEqualTo(Long.toString(shopOrderA));

        // 3. 售后列表与详情：仅见门店 A；传 locationId=storeB 返回空交集，传 storeId=storeB 返回 403，查门店 B 售后详情 163001
        JsonNode afterSalesA = getOk("/api/merchant/v1/after-sales", managerA);
        assertThat(afterSalesA.get("total").asLong()).isEqualTo(1L);
        assertThat(afterSalesA.at("/list/0/id").asString()).isEqualTo(Long.toString(afterSaleA));
        assertThat(getOk("/api/merchant/v1/after-sales?locationId=" + storeB, managerA).get("total").asLong()).isZero();
        assertThat(getRaw("/api/merchant/v1/after-sales?storeId=" + storeB, managerA).statusCode()).isEqualTo(403);
        getExpectCode("/api/merchant/v1/after-sales/" + afterSaleB, managerA, OrderErrorCode.ORDER_NOT_FOUND.code());
        assertThat(getOk("/api/merchant/v1/after-sales/" + afterSaleA, managerA).at("/summary/id").asString())
                .isEqualTo(Long.toString(afterSaleA));

        // 4. 库存列表与写操作：仅见门店 A；指定 locationId=storeB 返回 403
        JsonNode stocksA = getOk("/api/merchant/v1/inventory/stocks", managerA);
        assertThat(stocksA.get("total").asLong()).isEqualTo(1L);
        assertThat(stocksA.at("/list/0/locationId").asString()).isEqualTo(Long.toString(storeA));
        assertThat(getRaw("/api/merchant/v1/inventory/stocks?locationId=" + storeB, managerA).statusCode()).isEqualTo(403);
        assertThat(sendJson("POST", "/api/merchant/v1/inventory/stocks/adjust", managerA, key(), """
                {"locationId":"%d","skuId":"%d","bizType":"MANUAL_IN","quantity":1,"reason":"越权"}
                """.formatted(storeB, prodB.branchSkuId())).statusCode()).isEqualTo(403);

        // 5. 无权限写操作与跨端接口 -> 403 / 401
        assertThat(sendJson("PUT", "/api/merchant/v1/settings", managerA, null, """
                {"expressEnabled":true,"pickupEnabled":true,"inventoryMode":null,"unpaidCancelMinutes":15,
                 "autoConfirmDays":7,"pointsEarnPerYuan":1,"pointsPerYuan":100,"pointsMaxDeductRatio":50,
                 "afterSaleDays":7,"pickupOverdueDays":0,"signedAutoConfirmDays":3}
                """).statusCode()).isEqualTo(403);
        assertThat(sendJson("POST", "/api/merchant/v1/locations", managerA, null, """
                {"type":"STORE","name":"越权新店","code":"S999","pickupEnabled":true}
                """).statusCode()).isEqualTo(403);
        assertThat(sendJson("POST", "/api/merchant/v1/hq-products", managerA, null, """
                {"categoryId":"%d","title":"越权商品","fulfillmentType":"PICKUP_ONLY","presaleLeadMinutes":0,
                 "sevenDayReturn":false,"skus":[{"price":100}]}
                """.formatted(cat)).statusCode()).isEqualTo(403);
        assertThat(sendJson("POST", "/api/merchant/v1/coupons", managerA, null, """
                {"name":"越权券","type":"AMOUNT_OFF","thresholdAmount":100,"discountAmount":10,
                 "storeScope":"ALL","productScope":"ALL","validType":"RELATIVE","validDays":7,
                 "totalQty":10,"perCustomerLimit":1}
                """).statusCode()).isEqualTo(403);
        assertThat(sendJson("POST", "/api/merchant/v1/members/" + buyer.memberId() + "/points-adjust", managerA, key(), """
                {"points":10,"remark":"越权调分"}
                """).statusCode()).isEqualTo(403);
        assertThat(sendJson("POST", "/api/merchant/v1/staff", managerA, null, """
                {"phone":"13900001234","name":"越权他店店员","role":"CLERK","storeIds":["%d"]}
                """.formatted(storeB)).statusCode()).isEqualTo(403);
        assertThat(getRaw("/api/platform/v1/merchants", managerA).statusCode()).isEqualTo(401);
    }

    // =========================================================================
    // 场景 8c：停用（SUSPENDED）与套餐到期（planExpireAt 过期）商户拦截及恢复
    // =========================================================================

    @Test
    void scenario8c_suspendedAndExpiredMerchantInterceptAndRecovery() throws Exception {
        long planId = newPlan("QA标准版", 5, 100);
        long merchant = newMerchantWithPlan("PER_STORE", planId);
        String shop = shopCodeOf(merchant);
        long store = newStore(merchant, "旗舰店", true);
        LocalDate date = LocalDate.now(clock).plusDays(2);
        newPickupSlotRule(merchant, store, "10:00", "12:00", 60, 5);
        long cat = newCategory(merchant, "烘焙");
        ProductIds prod = newPerStoreProduct(merchant, store, cat, null, "牛角包", "PICKUP_ONLY", 100, 10);
        CustomerSession buyer = newCustomer(merchant, 0);
        String ownerBeforeSuspend = merchantToken(merchant);

        String previewBody = """
                {"storeId":"%d","items":[{"hqSkuId":"%d","qty":1}],"fulfillmentType":"PICKUP"}
                """.formatted(store, prod.hqSkuId());
        String orderBody = """
                {"storeId":"%d","items":[{"hqSkuId":"%d","qty":1}],"fulfillmentType":"PICKUP",
                 "pickupDate":"%s","pickupSlotStart":"10:00","pickupSlotEnd":"11:00"}
                """.formatted(store, prod.hqSkuId(), date);

        // 基线：正常营业下 C 端商品、预览、下单与商户后台均可用
        assertThat(getOk("/api/mall/v1/" + shop + "/shop", null).get("shopCode").asString()).isEqualTo(shop);
        assertThat(getOk("/api/mall/v1/" + shop + "/products?locationId=" + store, null).get("list").size()).isEqualTo(1);
        assertThat(getOk("/api/mall/v1/" + shop + "/products/" + prod.hqProductId() + "?locationId=" + store, null)
                .get("title").asString()).isEqualTo("牛角包");
        postMallOk(shop, "/orders/preview", buyer.bearer(), null, previewBody);
        assertThat(getOk("/api/merchant/v1/settings", ownerBeforeSuspend).get("planExpired").asBoolean()).isFalse();

        // 1. 平台停用商户（SUSPENDED）：C 端所有商品/浏览/预览/下单均拦截返回 111001，商户后台返回 401
        JsonNode suspended = postPlatformOk("/api/platform/v1/merchants/" + merchant + "/suspend",
                "{\"reason\":\"验收测试停用\"}");
        assertThat(suspended.get("status").asString()).isEqualTo("SUSPENDED");

        getExpectCode("/api/mall/v1/" + shop + "/shop", null, 111001);
        getExpectCode("/api/mall/v1/" + shop + "/products?locationId=" + store, null, 111001);
        getExpectCode("/api/mall/v1/" + shop + "/products/" + prod.hqProductId() + "?locationId=" + store, null, 111001);
        getExpectCode("/api/mall/v1/" + shop + "/catalog/products?storeId=" + store, null, 111001);
        postMallExpectCode(shop, "/orders/preview", buyer.bearer(), null, previewBody, 111001);
        postMallExpectCode(shop, "/orders", buyer.bearer(), key(), orderBody, 111001);
        assertThat(getRaw("/api/merchant/v1/settings", ownerBeforeSuspend).statusCode()).isEqualTo(401);
        assertThat(getRaw("/api/merchant/v1/dashboard/overview", ownerBeforeSuspend).statusCode()).isEqualTo(401);

        // 2. 平台恢复商户（ACTIVE）：C 端立即可重新访问与下单
        JsonNode resumed = postPlatformOk("/api/platform/v1/merchants/" + merchant + "/resume", "");
        assertThat(resumed.get("status").asString()).isEqualTo("ACTIVE");

        assertThat(getOk("/api/mall/v1/" + shop + "/products?locationId=" + store, null).get("list").size()).isEqualTo(1);
        postMallOk(shop, "/orders/preview", buyer.bearer(), null, previewBody);
        assertThat(postMallOk(shop, "/orders", buyer.bearer(), key(), orderBody).get("status").asString())
                .isEqualTo("CREATED");

        // 3. 套餐到期（plan_expire_at 过期）：C 端商品/预览/下单拦截返回 111001；商户后台仍可读设置并提示 planExpired=true
        jdbc.sql("UPDATE plat_merchant SET plan_expire_at = NOW(3) - INTERVAL 1 MINUTE WHERE id = ?")
                .param(merchant).update();

        getExpectCode("/api/mall/v1/" + shop + "/shop", null, 111001);
        getExpectCode("/api/mall/v1/" + shop + "/products?locationId=" + store, null, 111001);
        getExpectCode("/api/mall/v1/" + shop + "/products/" + prod.hqProductId() + "?locationId=" + store, null, 111001);
        postMallExpectCode(shop, "/orders/preview", buyer.bearer(), null, previewBody, 111001);
        postMallExpectCode(shop, "/orders", buyer.bearer(), key(), orderBody, 111001);

        Thread.sleep(1100); // JWT iat 精度为秒：确保恢复后重新登录的 token 晚于停用撤销时刻
        String freshOwner = merchantToken(merchant);
        assertThat(getOk("/api/merchant/v1/settings", freshOwner).get("planExpired").asBoolean()).isTrue();

        // 4. 平台续期套餐后：C 端立即恢复正常访问与下单
        String nextYear = LocalDate.now(clock).plusYears(1).atTime(23, 59, 0)
                .atOffset(ZoneOffset.ofHours(8)).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        JsonNode renewed = putPlatformOk("/api/platform/v1/merchants/" + merchant + "/plan",
                "{\"planId\":\"%d\",\"planExpireAt\":\"%s\"}".formatted(planId, nextYear));
        assertThat(renewed.get("planExpired").asBoolean()).isFalse();

        assertThat(getOk("/api/mall/v1/" + shop + "/products?locationId=" + store, null).get("list").size()).isEqualTo(1);
        postMallOk(shop, "/orders/preview", buyer.bearer(), null, previewBody);
        assertThat(postMallOk(shop, "/orders", buyer.bearer(), key(), orderBody).get("status").asString())
                .isEqualTo("CREATED");
    }

    // =========================================================================
    // 场景 9a：6 并发线程抢最后 1 件库存（ExecutorService + CountDownLatch）
    // =========================================================================

    @Test
    void scenario9a_sixThreadsRacingForLastStockUnitProducesExactlyOneWinner() throws Exception {
        int threads = 6;
        long merchant = newMerchant("PER_STORE", true, true);
        String shop = shopCodeOf(merchant);
        long store = newStore(merchant, "限购门店", true);
        LocalDate date = LocalDate.now(clock).plusDays(2);
        newPickupSlotRule(merchant, store, "10:00", "12:00", 60, 20);
        long cat = newCategory(merchant, "限量甜品");
        ProductIds prod = newPerStoreProduct(merchant, store, cat, null, "限量拿破仑", "PICKUP_ONLY", 100, 1);

        List<CustomerSession> buyers = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            buyers.add(newCustomer(merchant, 0));
        }

        String body = """
                {"storeId":"%d","items":[{"hqSkuId":"%d","qty":1}],"fulfillmentType":"PICKUP",
                 "pickupDate":"%s","pickupSlotStart":"10:00","pickupSlotEnd":"11:00"}
                """.formatted(store, prod.hqSkuId(), date);

        List<RaceOutcome> outcomes = runConcurrent(threads, idx -> {
            HttpResponse<String> resp = sendJson("POST", "/api/mall/v1/" + shop + "/orders",
                    buyers.get(idx).bearer(), key(), body);
            assertThat(resp.statusCode()).as(resp.body()).isEqualTo(200);
            JsonNode payload = json.readTree(resp.body());
            return new RaceOutcome(buyers.get(idx).customerId(), payload.get("code").asInt(),
                    payload.get("data"), resp.body());
        });

        List<RaceOutcome> winners = outcomes.stream().filter(o -> o.code() == 0).toList();
        List<RaceOutcome> losers = outcomes.stream().filter(o -> o.code() != 0).toList();

        assertThat(winners).as("6 并发抢最后 1 件库存必须恰好 1 笔成功: %s", outcomes).hasSize(1);
        assertThat(losers).hasSize(threads - 1);
        Set<Integer> stockCodes = Set.of(OrderErrorCode.STOCK_NOT_ENOUGH.code(), InventoryErrorCode.STOCK_NOT_ENOUGH.code());
        for (RaceOutcome loser : losers) {
            assertThat(loser.code()).as("败者应返回库存不足: %s", loser.rawBody()).isIn(stockCodes);
        }

        // 严禁超卖或负库存，流水与订单仅胜者一笔
        assertThat(stockAvailable(merchant, store, prod.branchSkuId())).isZero();
        String winnerShopNo = winners.getFirst().data().get("shopOrderNo").asString();
        assertThat(jdbc.sql("SELECT CONCAT(biz_type, ':', change_qty, ':', biz_no) FROM inv_stock_ledger WHERE merchant_id = ?")
                .param(merchant).query(String.class).list())
                .containsExactly("ORDER_DEDUCT:-1:" + winnerShopNo);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order WHERE merchant_id = ? AND level = 'PAY'")
                .param(merchant).query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT customer_id FROM ord_order WHERE merchant_id = ? AND level = 'SHOP'")
                .param(merchant).query(Long.class).single()).isEqualTo(winners.getFirst().customerId());
    }

    // =========================================================================
    // 场景 9b：6 并发线程抢最后 1 个自提时段名额（ExecutorService + CountDownLatch）
    // =========================================================================

    @Test
    void scenario9b_sixThreadsRacingForLastPickupSlotProducesExactlyOneWinner() throws Exception {
        int threads = 6;
        long merchant = newMerchant("PER_STORE", true, true);
        String shop = shopCodeOf(merchant);
        long store = newStore(merchant, "热销自提店", true);
        LocalDate date = LocalDate.now(clock).plusDays(2);
        newPickupSlotRule(merchant, store, "10:00", "12:00", 60, 1);
        long cat = newCategory(merchant, "热销系列");

        List<CustomerSession> buyers = new ArrayList<>();
        List<ProductIds> products = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            buyers.add(newCustomer(merchant, 0));
            products.add(newPerStoreProduct(merchant, store, cat, null, "自提商品" + i, "PICKUP_ONLY", 100, 5));
        }

        List<RaceOutcome> outcomes = runConcurrent(threads, idx -> {
            String body = """
                    {"storeId":"%d","items":[{"hqSkuId":"%d","qty":1}],"fulfillmentType":"PICKUP",
                     "pickupDate":"%s","pickupSlotStart":"10:00","pickupSlotEnd":"11:00"}
                    """.formatted(store, products.get(idx).hqSkuId(), date);
            HttpResponse<String> resp = sendJson("POST", "/api/mall/v1/" + shop + "/orders",
                    buyers.get(idx).bearer(), key(), body);
            assertThat(resp.statusCode()).as(resp.body()).isEqualTo(200);
            JsonNode payload = json.readTree(resp.body());
            return new RaceOutcome(buyers.get(idx).customerId(), payload.get("code").asInt(),
                    payload.get("data"), resp.body());
        });

        List<RaceOutcome> winners = outcomes.stream().filter(o -> o.code() == 0).toList();
        List<RaceOutcome> losers = outcomes.stream().filter(o -> o.code() != 0).toList();

        assertThat(winners).as("6 并发抢最后 1 个自提时段名额必须恰好 1 笔成功: %s", outcomes).hasSize(1);
        assertThat(losers).hasSize(threads - 1);
        Set<Integer> slotCodes = Set.of(StoreErrorCode.PICKUP_SLOT_FULL.code(), OrderErrorCode.PICKUP_SLOT_UNAVAILABLE.code());
        for (RaceOutcome loser : losers) {
            assertThat(loser.code()).as("败者应返回自提时段已满: %s", loser.rawBody()).isIn(slotCodes);
        }

        // 已占用数精确等于上限 1 不超约，败者库存完全回滚
        assertThat(slotBooked(merchant, store, date, "10:00")).isEqualTo(1);
        String winnerShopNo = winners.getFirst().data().get("shopOrderNo").asString();
        assertThat(jdbc.sql("SELECT biz_no FROM store_pickup_slot_reservation WHERE merchant_id = ? AND status = 'RESERVED'")
                .param(merchant).query(String.class).list()).containsExactly(winnerShopNo);

        int stockFourCount = 0;
        int stockFiveCount = 0;
        for (ProductIds p : products) {
            int avail = stockAvailable(merchant, store, p.branchSkuId());
            if (avail == 4) {
                stockFourCount++;
            } else if (avail == 5) {
                stockFiveCount++;
            }
        }
        assertThat(stockFourCount).isEqualTo(1);
        assertThat(stockFiveCount).isEqualTo(threads - 1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM inv_stock_ledger WHERE merchant_id = ?")
                .param(merchant).query(Integer.class).single()).isEqualTo(1);
    }

    // =========================================================================
    // 场景 9c：支付成功回调并发/重复投递幂等 + 退款成功回调并发/重复投递全套结算幂等
    // =========================================================================

    @Test
    void scenario9c_concurrentPaymentAndRefundCallbacksAreStrictlyIdempotent() throws Exception {
        int threads = 6;
        long merchant = newMerchant("PER_STORE", true, true);
        String shop = shopCodeOf(merchant);
        long store = newStore(merchant, "回调幂等门店", true);
        LocalDate date = LocalDate.now(clock).plusDays(2);
        newPickupSlotRule(merchant, store, "10:00", "12:00", 60, 2);
        long cat = newCategory(merchant, "蛋糕");
        ProductIds prod = newPerStoreProduct(merchant, store, cat, null, "提拉米苏", "PICKUP_ONLY", 550, 5);

        // 下单：2 件 × 550 = 1100 分，券减 50 分，积分抵扣 50 分 -> 实付 1000 分（满 1 元赠 1 分 -> 赠 10 积分）
        CustomerSession buyer = newCustomer(merchant, 200);
        long couponId = newCoupon(merchant, buyer.customerId(), buyer.memberId(), 500, 50);

        JsonNode created = postMallOk(shop, "/orders", buyer.bearer(), key(), """
                {
                  "storeId":"%d",
                  "items":[{"hqSkuId":"%d","qty":2}],
                  "fulfillmentType":"PICKUP",
                  "pickupDate":"%s",
                  "pickupSlotStart":"10:00",
                  "pickupSlotEnd":"11:00",
                  "memberCouponId":"%d",
                  "requestedPoints":50
                }
                """.formatted(store, prod.hqSkuId(), date, couponId));
        long payOrderId = Long.parseLong(created.get("payOrderId").asString());
        long shopOrderId = Long.parseLong(created.get("shopOrderId").asString());
        assertThat(created.get("payAmount").asLong()).isEqualTo(1000L);

        String payNo = createPayment(shop, buyer.bearer(), payOrderId);
        String paySig = "qa-pay-sig-" + UUID.randomUUID();
        String payNotifyId = "qa-pay-notify-" + UUID.randomUUID();
        createdNotifyIds.add(payNotifyId);
        LocalDateTime paidAt = LocalDateTime.now(clock).withNano(0);
        stubChannel.notificationsBySignature.put(paySig, new ChannelNotification(
                payNotifyId,
                ChannelNotification.Type.PAYMENT,
                new ChannelOrder("MOCK-" + shop, payNo, "WX_TRD_" + payNo, ChannelTradeStatus.PAID,
                        "SUCCESS", 1000L, 1000L, paidAt, null),
                null));

        // 1. 6 线程并发 + 1 次顺序重放投递同一微信支付成功回调
        List<HttpResponse<String>> payCallbacks = runConcurrent(threads, idx -> sendWechatCallback(paySig, payNotifyId));
        payCallbacks.add(sendWechatCallback(paySig, payNotifyId));
        for (HttpResponse<String> resp : payCallbacks) {
            assertThat(resp.statusCode()).as("支付回调应全部 200 SUCCESS，实际: %s", resp.body()).isEqualTo(200);
            assertThat(json.readTree(resp.body()).get("code").asString()).isEqualTo("SUCCESS");
        }

        // 校验支付单、三级订单、日志、库存、优惠券、outbox 仅执行一次
        var payRecord = jdbc.sql("SELECT status, paid_amount, version FROM pay_payment WHERE merchant_id = ? AND pay_no = ?")
                .params(merchant, payNo).query().singleRow();
        assertThat(payRecord.get("status")).isEqualTo("SUCCESS");
        assertThat(((Number) payRecord.get("paid_amount")).longValue()).isEqualTo(1000L);
        assertThat(((Number) payRecord.get("version")).intValue()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT level FROM ord_order WHERE merchant_id = ? AND status = 'PAID'")
                .param(merchant).query(String.class).list()).containsExactlyInAnyOrder("PAY", "SHOP", "ITEM");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order_operate_log WHERE merchant_id = ? AND remark = ?")
                .params(merchant, payNo).query(Integer.class).single()).isEqualTo(3);
        assertThat(stockAvailable(merchant, store, prod.branchSkuId())).isEqualTo(3);
        assertThat(couponStatus(couponId)).isEqualTo("USED");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic = 'order-paid'")
                .param(merchant).query(Integer.class).single()).isEqualTo(1);

        // 并发/重复消费 order-paid 事件（赠分 + 自提核销码）：各严格执行一次
        String outboxPayload = jdbc.sql("SELECT payload FROM sys_mq_outbox WHERE merchant_id = ? AND topic = 'order-paid'")
                .param(merchant).query(String.class).single();
        OrderPaidEvent paidEvent = json.readValue(outboxPayload, OrderPaidEvent.class);
        List<Integer> earnedResults = runConcurrent(threads, idx -> {
            int pts = orderPaidPointsService.handleOrderPaid(paidEvent);
            orderPaidFulfillmentService.handleOrderPaid(paidEvent);
            return pts;
        });
        assertThat(earnedResults).containsOnly(10);
        // 初始 200 - 抵扣 50 + 支付赠分 10 = 160；EARN 流水仅 1 条，自提核销码仅 1 个
        assertThat(pointsBalance(buyer.memberId())).isEqualTo(160);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE merchant_id = ? AND biz_type = 'EARN'")
                .param(merchant).query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT order_count FROM mbr_member WHERE id = ?")
                .param(buyer.memberId()).query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ful_pickup_code WHERE merchant_id = ? AND shop_order_id = ?")
                .params(merchant, shopOrderId).query(Integer.class).single()).isEqualTo(1);

        // 2. 发起整单仅退款（渠道返回 PROCESSING，等待微信退款成功回调）
        long itemOrderId = jdbc.sql("SELECT id FROM ord_order WHERE merchant_id = ? AND parent_order_id = ? AND level = 'ITEM'")
                .params(merchant, shopOrderId).query(Long.class).single();
        stubChannel.defaultRefundStatus = ChannelRefundStatus.PROCESSING;
        JsonNode sale = postMallOk(shop, "/after-sales", buyer.bearer(), key(), """
                {"shopOrderId":"%d","type":"REFUND_ONLY","items":[{"itemOrderId":"%d","quantity":2}],"reason":"并发退款回调测试"}
                """.formatted(shopOrderId, itemOrderId));
        long afterSaleId = Long.parseLong(sale.get("id").asString());
        assertThat(sale.get("status").asString()).isEqualTo("REFUNDING");
        String refundNo = jdbc.sql("SELECT refund_no FROM pay_refund WHERE merchant_id = ? AND after_sale_id = ?")
                .params(merchant, afterSaleId).query(String.class).single();

        String refundSig = "qa-ref-sig-" + UUID.randomUUID();
        String refundNotifyId = "qa-ref-notify-" + UUID.randomUUID();
        createdNotifyIds.add(refundNotifyId);
        LocalDateTime refundedAt = LocalDateTime.now(clock).withNano(0);
        stubChannel.notificationsBySignature.put(refundSig, new ChannelNotification(
                refundNotifyId,
                ChannelNotification.Type.REFUND,
                null,
                new ChannelRefund("MOCK-" + shop, payNo, refundNo, "WX_REF_" + refundNo, "WX_TRD_" + payNo,
                        ChannelRefundStatus.SUCCESS, 1000L, 1000L, refundedAt)));

        // 6 线程并发 + 1 次顺序重放投递同一微信退款成功回调
        List<HttpResponse<String>> refundCallbacks = runConcurrent(threads, idx -> sendWechatCallback(refundSig, refundNotifyId));
        refundCallbacks.add(sendWechatCallback(refundSig, refundNotifyId));
        for (HttpResponse<String> resp : refundCallbacks) {
            assertThat(resp.statusCode()).as("退款回调应全部 200 SUCCESS，实际: %s", resp.body()).isEqualTo(200);
            assertThat(json.readTree(resp.body()).get("code").asString()).isEqualTo("SUCCESS");
        }

        // 3. 严格校验退款全套结算仅执行一次（无重复入账、无重复回补、无重复扣减）
        assertThat(jdbc.sql("SELECT status FROM pay_refund WHERE merchant_id = ? AND refund_no = ?")
                .params(merchant, refundNo).query(String.class).single()).isEqualTo("SUCCESS");
        assertThat(jdbc.sql("SELECT refunded_amount FROM pay_payment WHERE merchant_id = ? AND pay_no = ?")
                .params(merchant, payNo).query(Long.class).single()).isEqualTo(1000L);
        assertThat(jdbc.sql("SELECT status FROM ord_after_sale WHERE id = ?")
                .param(afterSaleId).query(String.class).single()).isEqualTo("REFUNDED");

        // 订单三级关闭 + 日志唯一
        assertThat(jdbc.sql("SELECT level FROM ord_order WHERE merchant_id = ? AND status = 'CLOSED'")
                .param(merchant).query(String.class).list()).containsExactlyInAnyOrder("PAY", "SHOP", "ITEM");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order_operate_log WHERE merchant_id = ? AND operate_type = 'REFUND_SUCCESS'")
                .param(merchant).query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order_operate_log WHERE merchant_id = ? AND operate_type = 'CLOSE'")
                .param(merchant).query(Integer.class).single()).isEqualTo(3);

        // 库存回补 1 次（恢复至 5）
        assertThat(stockAvailable(merchant, store, prod.branchSkuId())).isEqualTo(5);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM inv_stock_ledger WHERE merchant_id = ? AND biz_type = 'REFUND_RETURN'")
                .param(merchant).query(Integer.class).single()).isEqualTo(1);

        // 积分：160 + 退还抵扣 50 - 扣回赠分 10 = 200，各流水严格 1 条
        assertThat(pointsBalance(buyer.memberId())).isEqualTo(200);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE merchant_id = ? AND biz_type = 'USE_RETURN'")
                .param(merchant).query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE merchant_id = ? AND biz_type = 'EARN_REVOKE'")
                .param(merchant).query(Integer.class).single()).isEqualTo(1);

        // 整单返券恢复 UNUSED
        var returnedCoupon = jdbc.sql("SELECT status, shop_order_id FROM mkt_member_coupon WHERE id = ?")
                .param(couponId).query().singleRow();
        assertThat(returnedCoupon.get("status")).isEqualTo("UNUSED");
        assertThat(returnedCoupon.get("shop_order_id")).isNull();

        // 自提核销码作废 + 自提时段释放
        assertThat(MerchantContext.callAs(merchant,
                () -> pickupCodeApi.findByShopOrderId(shopOrderId).orElseThrow().getStatus()))
                .isEqualTo(PickupCodeStatus.VOID);
        assertThat(slotBooked(merchant, store, date, "10:00")).isZero();
        assertThat(jdbc.sql("SELECT status FROM store_pickup_slot_reservation WHERE merchant_id = ?")
                .param(merchant).query(String.class).single()).isEqualTo("RELEASED");

        // 退款成功通知短信仅 1 条
        assertThat(jdbc.sql("""
                SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ? AND msg_key = ?
                """).params(merchant, SmsNotificationEvent.TOPIC, "refund-succeeded:" + merchant + ":" + afterSaleId)
                .query(Integer.class).single()).isEqualTo(1);
    }

    // =========================================================================
    // 并发执行器（ExecutorService + CountDownLatch）
    // =========================================================================

    @FunctionalInterface
    private interface IndexedAction<T> {
        T run(int index) throws Exception;
    }

    private <T> List<T> runConcurrent(int threads, IndexedAction<T> action) throws Exception {
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<T>> futures = new ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                int idx = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                    return action.run(idx);
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<T> results = new ArrayList<>(threads);
            for (Future<T> f : futures) {
                results.add(f.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    // =========================================================================
    // HTTP 辅助方法
    // =========================================================================

    private HttpResponse<String> getRaw(String path, String auth) throws Exception {
        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(15))
                .GET();
        if (auth != null) {
            req.header("Authorization", auth);
        }
        return http.send(req.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> sendJson(String method, String path, String auth, String idempotencyKey, String body)
            throws Exception {
        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body == null ? "" : body));
        if (auth != null) {
            req.header("Authorization", auth);
        }
        if (idempotencyKey != null) {
            req.header("Idempotency-Key", idempotencyKey);
        }
        return http.send(req.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode getOk(String path, String auth) throws Exception {
        HttpResponse<String> resp = getRaw(path, auth);
        assertThat(resp.statusCode()).as("GET %s -> %s", path, resp.body()).isEqualTo(200);
        JsonNode root = json.readTree(resp.body());
        assertThat(root.get("code").asInt()).as("GET %s -> %s", path, resp.body()).isZero();
        return root.get("data");
    }

    private void getExpectCode(String path, String auth, int expectedCode) throws Exception {
        HttpResponse<String> resp = getRaw(path, auth);
        assertThat(resp.statusCode()).as("GET %s -> %s", path, resp.body()).isEqualTo(200);
        assertThat(json.readTree(resp.body()).get("code").asInt()).as("GET %s -> %s", path, resp.body())
                .isEqualTo(expectedCode);
    }

    private JsonNode postMallOk(String shop, String subPath, String auth, String idemKey, String body) throws Exception {
        HttpResponse<String> resp = sendJson("POST", "/api/mall/v1/" + shop + subPath, auth, idemKey, body);
        assertThat(resp.statusCode()).as("POST %s -> %s", subPath, resp.body()).isEqualTo(200);
        JsonNode root = json.readTree(resp.body());
        assertThat(root.get("code").asInt()).as("POST %s -> %s", subPath, resp.body()).isZero();
        return root.get("data");
    }

    private void postMallExpectCode(String shop, String subPath, String auth, String idemKey, String body, int code)
            throws Exception {
        HttpResponse<String> resp = sendJson("POST", "/api/mall/v1/" + shop + subPath, auth, idemKey, body);
        assertThat(resp.statusCode()).as("POST %s -> %s", subPath, resp.body()).isEqualTo(200);
        assertThat(json.readTree(resp.body()).get("code").asInt()).as("POST %s -> %s", subPath, resp.body())
                .isEqualTo(code);
    }

    private void patchExpectCode(String path, String auth, String body, int code) throws Exception {
        HttpResponse<String> resp = sendJson("PATCH", path, auth, null, body);
        assertThat(resp.statusCode()).as("PATCH %s -> %s", path, resp.body()).isEqualTo(200);
        assertThat(json.readTree(resp.body()).get("code").asInt()).as("PATCH %s -> %s", path, resp.body())
                .isEqualTo(code);
    }

    private void putExpectCode(String path, String auth, String body, int code) throws Exception {
        HttpResponse<String> resp = sendJson("PUT", path, auth, null, body);
        assertThat(resp.statusCode()).as("PUT %s -> %s", path, resp.body()).isEqualTo(200);
        assertThat(json.readTree(resp.body()).get("code").asInt()).as("PUT %s -> %s", path, resp.body())
                .isEqualTo(code);
    }

    private JsonNode postPlatformOk(String path, String body) throws Exception {
        HttpResponse<String> resp = sendJson("POST", path, platformToken(), null, body);
        assertThat(resp.statusCode()).as("POST %s -> %s", path, resp.body()).isEqualTo(200);
        JsonNode root = json.readTree(resp.body());
        assertThat(root.get("code").asInt()).as("POST %s -> %s", path, resp.body()).isZero();
        return root.get("data");
    }

    private JsonNode putPlatformOk(String path, String body) throws Exception {
        HttpResponse<String> resp = sendJson("PUT", path, platformToken(), null, body);
        assertThat(resp.statusCode()).as("PUT %s -> %s", path, resp.body()).isEqualTo(200);
        JsonNode root = json.readTree(resp.body());
        assertThat(root.get("code").asInt()).as("PUT %s -> %s", path, resp.body()).isZero();
        return root.get("data");
    }

    private String addCartItem(String shop, String bearer, long storeId, long hqSkuId, int qty) throws Exception {
        postMallOk(shop, "/cart/items", bearer, key(),
                "{\"storeId\":\"%d\",\"hqSkuId\":\"%d\",\"qty\":%d}".formatted(storeId, hqSkuId, qty));
        return jdbc.sql("SELECT id FROM ord_cart_item WHERE hq_sku_id = ? ORDER BY id DESC LIMIT 1")
                .param(hqSkuId).query(String.class).single();
    }

    private String createAddress(String shop, String bearer, String province, String city, String district) throws Exception {
        return postMallOk(shop, "/addresses", bearer, null, """
                {"receiverName":"收货人","receiverPhone":"13800138000","provinceCode":"%s",
                 "cityCode":"%s","districtCode":"%s","detail":"南京西路 188 号"}
                """.formatted(province, city, district)).get("id").asString();
    }

    private String createPayment(String shop, String bearer, long payOrderId) throws Exception {
        JsonNode pay = postMallOk(shop, "/payments", bearer, key(), """
                {"payOrderId":"%d","scene":"H5","returnUrl":"/s/%s/orders/%d/pay-result"}
                """.formatted(payOrderId, shop, payOrderId));
        return pay.get("payNo").asString();
    }

    private void sendPaymentSuccessCallback(long merchant, String shop, String payNo, long amount) throws Exception {
        String sig = "qa-sig-" + UUID.randomUUID();
        String notifyId = "qa-notify-" + UUID.randomUUID();
        createdNotifyIds.add(notifyId);
        stubChannel.notificationsBySignature.put(sig, new ChannelNotification(
                notifyId,
                ChannelNotification.Type.PAYMENT,
                new ChannelOrder("MOCK-" + shop, payNo, "WX_TRD_" + payNo, ChannelTradeStatus.PAID,
                        "SUCCESS", amount, amount, LocalDateTime.now(clock).withNano(0), null),
                null));
        HttpResponse<String> resp = sendWechatCallback(sig, notifyId);
        assertThat(resp.statusCode()).as(resp.body()).isEqualTo(200);
        assertThat(json.readTree(resp.body()).get("code").asString()).isEqualTo("SUCCESS");
    }

    private HttpResponse<String> sendWechatCallback(String sig, String notifyId) throws Exception {
        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/callback/v1/payments/wechat"))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .header("Wechatpay-Serial", "QA-SERIAL-1")
                .header("Wechatpay-Timestamp", "1700000000")
                .header("Wechatpay-Nonce", "qa-nonce")
                .header("Wechatpay-Signature", sig)
                .POST(HttpRequest.BodyPublishers.ofString("{\"id\":\"" + notifyId + "\"}"))
                .build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private void dispatchOrderPaidEvents(long merchant, long payOrderId) {
        String payload = jdbc.sql("""
                SELECT payload FROM sys_mq_outbox WHERE merchant_id = ? AND topic = 'order-paid'
                ORDER BY id DESC LIMIT 1
                """).param(merchant).query(String.class).single();
        OrderPaidEvent event = json.readValue(payload, OrderPaidEvent.class);
        assertThat(event.getPayOrderId()).isEqualTo(payOrderId);
        orderPaidPointsService.handleOrderPaid(event);
        orderPaidFulfillmentService.handleOrderPaid(event);
    }

    private long createAndPayPickupOrder(long merchant, String shop, long storeId, long hqSkuId, LocalDate date,
                                         CustomerSession buyer, long amount) throws Exception {
        JsonNode created = postMallOk(shop, "/orders", buyer.bearer(), key(), """
                {"storeId":"%d","items":[{"hqSkuId":"%d","qty":1}],"fulfillmentType":"PICKUP",
                 "pickupDate":"%s","pickupSlotStart":"10:00","pickupSlotEnd":"11:00"}
                """.formatted(storeId, hqSkuId, date));
        long payId = Long.parseLong(created.get("payOrderId").asString());
        long shopId = Long.parseLong(created.get("shopOrderId").asString());
        String payNo = createPayment(shop, buyer.bearer(), payId);
        sendPaymentSuccessCallback(merchant, shop, payNo, amount);
        return shopId;
    }

    // =========================================================================
    // 测试数据构造与查询辅助
    // =========================================================================

    private long newPlan(String name, int maxStores, int maxProducts) {
        long id = nextSeq();
        jdbc.sql("""
                INSERT INTO plat_plan (id, name, max_stores, max_products, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, name + "-" + id, maxStores, maxProducts).update();
        createdPlans.add(id);
        return id;
    }

    private long newMerchant(String inventoryMode, boolean expressEnabled, boolean pickupEnabled) {
        long id = nextSeq();
        String code = "qa" + id;
        jdbc.sql("""
                INSERT INTO plat_merchant
                    (id, shop_code, name, business_mode, inventory_mode, inventory_mode_locked,
                     express_enabled, pickup_enabled, wx_sub_mchid, status, created_at, updated_at)
                VALUES (?, ?, ?, 'CHAIN', ?, 1, ?, ?, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, code, "QA商户" + id, inventoryMode, expressEnabled, pickupEnabled, "MOCK-" + code).update();
        jdbc.sql("""
                INSERT INTO plat_merchant_setting
                    (merchant_id, unpaid_cancel_minutes, auto_confirm_days, points_earn_per_yuan, points_per_yuan,
                     points_max_deduct_ratio, after_sale_days, pickup_overdue_days, signed_auto_confirm_days,
                     created_at, updated_at)
                VALUES (?, 15, 7, 1, 100, 50, 7, 0, 3, NOW(3), NOW(3))
                """).param(id).update();
        createdMerchants.add(id);
        return id;
    }

    private long newMerchantWithPlan(String inventoryMode, long planId) {
        long id = newMerchant(inventoryMode, true, true);
        jdbc.sql("UPDATE plat_merchant SET plan_id = ?, plan_expire_at = NOW(3) + INTERVAL 30 DAY WHERE id = ?")
                .params(planId, id).update();
        return id;
    }

    private String shopCodeOf(long merchantId) {
        return "qa" + merchantId;
    }

    private long newStore(long merchantId, String name, boolean pickupEnabled) {
        long id = nextSeq();
        jdbc.sql("""
                INSERT INTO store_location
                    (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled, status, deleted, created_at, updated_at)
                VALUES (?, ?, 'STORE', 0, ?, ?, ?, 'ACTIVE', 0, NOW(3), NOW(3))
                """).params(id, merchantId, name, "S" + id, pickupEnabled).update();
        return id;
    }

    private void newPickupSlotRule(long merchantId, long locationId, String start, String end, int minutes, int capacity) {
        jdbc.sql("""
                INSERT INTO store_pickup_slot_rule
                    (id, merchant_id, location_id, weekdays, start_time, end_time, slot_minutes, capacity_per_slot,
                     created_at, updated_at)
                VALUES (?, ?, ?, '1,2,3,4,5,6,7', ?, ?, ?, ?, NOW(3), NOW(3))
                """).params(nextSeq(), merchantId, locationId, start, end, minutes, capacity).update();
    }

    private long newCategory(long merchantId, String name) {
        long id = nextSeq();
        jdbc.sql("""
                INSERT INTO prd_category (id, merchant_id, parent_id, name, sort, created_at, updated_at)
                VALUES (?, ?, 0, ?, 0, NOW(3), NOW(3))
                """).params(id, merchantId, name).update();
        return id;
    }

    private long newFreightTemplate(long merchantId, String provinceCode, int firstUnit, int firstFee,
                                    int addUnit, int addFee) {
        long id = nextSeq();
        jdbc.sql("""
                INSERT INTO ful_freight_template (id, merchant_id, name, charge_type, created_at, updated_at)
                VALUES (?, ?, 'QA运费模板', 'BY_PIECE', NOW(3), NOW(3))
                """).params(id, merchantId).update();
        jdbc.sql("""
                INSERT INTO ful_freight_rule
                    (id, merchant_id, template_id, region_codes, is_default, deliverable,
                     first_unit, first_fee, additional_unit, additional_fee, created_at, updated_at)
                VALUES (?, ?, ?, ?, 1, 1, ?, ?, ?, ?, NOW(3), NOW(3))
                """).params(nextSeq(), merchantId, id, "[\"" + provinceCode + "\"]", firstUnit, firstFee, addUnit, addFee)
                .update();
        return id;
    }

    private ProductIds newPerStoreProduct(long merchantId, long storeId, long categoryId, Long freightTemplateId,
                                          String title, String fulfillmentType, long storePrice, int stockQty) {
        long hqProdId = nextSeq();
        long branchProdId = nextSeq();
        long hqSkuId = nextSeq();
        long branchSkuId = nextSeq();
        jdbc.sql("""
                INSERT INTO prd_product
                    (id, merchant_id, owner_type, location_id, source_product_id, category_id, title,
                     image_keys, detail_html, fulfillment_type, presale_lead_minutes, freight_template_id,
                     seven_day_return, status, created_at, updated_at)
                VALUES (?, ?, 'HQ', 0, 0, ?, ?, '[]', '', ?, 0, ?, 1, 'ON_SALE', NOW(3), NOW(3)),
                       (?, ?, 'BRANCH', ?, ?, ?, ?, '[]', '', ?, 0, ?, 1, 'ON_SALE', NOW(3), NOW(3))
                """).params(
                hqProdId, merchantId, categoryId, title, fulfillmentType, freightTemplateId,
                branchProdId, merchantId, storeId, hqProdId, categoryId, title, fulfillmentType, freightTemplateId).update();
        jdbc.sql("""
                INSERT INTO prd_sku
                    (id, merchant_id, product_id, owner_type, location_id, source_sku_id,
                     spec_json, spec_text, price, status, created_at, updated_at)
                VALUES (?, ?, ?, 'HQ', 0, 0, '{"规格":"标准"}', '标准', ?, 'ACTIVE', NOW(3), NOW(3)),
                       (?, ?, ?, 'BRANCH', ?, ?, '{"规格":"标准"}', '标准', ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(
                hqSkuId, merchantId, hqProdId, storePrice + 50,
                branchSkuId, merchantId, branchProdId, storeId, hqSkuId, storePrice).update();
        jdbc.sql("""
                INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, warn_threshold, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 0, NOW(3), NOW(3))
                """).params(nextSeq(), merchantId, storeId, branchSkuId, stockQty).update();
        return new ProductIds(hqProdId, branchProdId, hqSkuId, branchSkuId);
    }

    private void newFullReduction(long merchantId, long threshold, long reduce) {
        jdbc.sql("""
                INSERT INTO mkt_full_reduction
                    (id, merchant_id, name, tiers, store_scope, product_scope, start_at, end_at, status, created_at, updated_at)
                VALUES (?, ?, 'QA满减', ?, 'ALL', 'ALL', '2020-01-01', '2099-01-01', 'ACTIVE', NOW(3), NOW(3))
                """).params(nextSeq(), merchantId, "[{\"threshold\":%d,\"reduce\":%d}]".formatted(threshold, reduce)).update();
    }

    private long newCoupon(long merchantId, long customerId, long memberId, long threshold, long discount) {
        long templateId = nextSeq();
        long memberCouponId = nextSeq();
        jdbc.sql("""
                INSERT INTO mkt_coupon_template
                    (id, merchant_id, name, type, threshold_amount, discount_amount, store_scope, product_scope,
                     valid_type, valid_days, total_qty, issued_qty, per_customer_limit, status, created_at, updated_at)
                VALUES (?, ?, 'QA立减券', 'AMOUNT_OFF', ?, ?, 'ALL', 'ALL', 'RELATIVE', 30, 10, 1, 1, 'ACTIVE', NOW(3), NOW(3))
                """).params(templateId, merchantId, threshold, discount).update();
        jdbc.sql("""
                INSERT INTO mkt_member_coupon
                    (id, merchant_id, template_id, customer_id, member_id, status, valid_start, valid_end, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'UNUSED', '2020-01-01', '2099-01-01', NOW(3), NOW(3))
                """).params(memberCouponId, merchantId, templateId, customerId, memberId).update();
        return memberCouponId;
    }

    private CustomerSession newCustomer(long merchantId, int initialPoints) {
        long customerId = nextSeq();
        long memberId = nextSeq();
        String phone = "138" + String.format("%08d", customerId % 100_000_000L);
        jdbc.sql("""
                INSERT INTO auth_customer (id, phone, nickname, status, deleted, created_at, updated_at)
                VALUES (?, ?, ?, 'ACTIVE', 0, NOW(3), NOW(3))
                """).params(customerId, phone, "QA顾客" + (customerId % 10000)).update();
        jdbc.sql("""
                INSERT INTO mbr_member
                    (id, merchant_id, customer_id, phone_last4, points_balance, total_paid_amount, order_count,
                     joined_at, version, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 0, 0, NOW(3), 0, NOW(3), NOW(3))
                """).params(memberId, merchantId, customerId, phone.substring(7), initialPoints).update();
        createdCustomers.add(customerId);
        return new CustomerSession(customerId, memberId, "Bearer " + tokens.issue(LoginUser.customer(customerId)));
    }

    private String staffToken(long merchantId, String role, long... locationIds) {
        long staffId = nextSeq();
        jdbc.sql("""
                INSERT INTO auth_staff_account (id, phone, password_hash, name, status, created_at, updated_at)
                VALUES (?, ?, NULL, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(staffId, "qa-s-" + staffId, "QA员工" + staffId).update();
        boolean all = "OWNER".equals(role) || "ADMIN".equals(role);
        jdbc.sql("""
                INSERT INTO auth_merchant_staff
                    (id, merchant_id, account_id, role, all_locations, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(staffId, merchantId, staffId, role, all).update();
        for (long locId : locationIds) {
            jdbc.sql("""
                    INSERT INTO auth_staff_location_relation (id, merchant_id, staff_id, location_id, created_at, updated_at)
                    VALUES (?, ?, ?, ?, NOW(3), NOW(3))
                    """).params(nextSeq(), merchantId, staffId, locId).update();
        }
        return "Bearer " + tokens.issue(LoginUser.merchant(staffId, merchantId, role));
    }

    private long seedPendingReviewAfterSale(long merchantId, long shopOrderId, long locationId) {
        long itemOrderId = jdbc.sql("""
                SELECT id FROM ord_order WHERE merchant_id = ? AND parent_order_id = ? AND level = 'ITEM' LIMIT 1
                """).params(merchantId, shopOrderId).query(Long.class).single();
        long afterSaleId = ids.nextId();
        jdbc.sql("""
                INSERT INTO ord_after_sale
                    (id, merchant_id, after_sale_no, shop_order_id, location_id, type, status, reason,
                     refund_amount, refund_points, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'RETURN_REFUND', 'PENDING_REVIEW', '门店权限测试', 100, 0, NOW(3), NOW(3))
                """).params(afterSaleId, merchantId, numbers.next(), shopOrderId, locationId).update();
        jdbc.sql("""
                INSERT INTO ord_after_sale_item
                    (id, merchant_id, after_sale_id, item_order_id, quantity, refund_amount, refund_points, created_at, updated_at)
                VALUES (?, ?, ?, ?, 1, 100, 0, NOW(3), NOW(3))
                """).params(ids.nextId(), merchantId, afterSaleId, itemOrderId).update();
        return afterSaleId;
    }

    private int stockAvailable(long merchantId, long locationId, long skuId) {
        return jdbc.sql("SELECT available FROM inv_sku_stock WHERE merchant_id = ? AND location_id = ? AND sku_id = ?")
                .params(merchantId, locationId, skuId).query(Integer.class).single();
    }

    private String couponStatus(long couponId) {
        return jdbc.sql("SELECT status FROM mkt_member_coupon WHERE id = ?")
                .param(couponId).query(String.class).single();
    }

    private int pointsBalance(long memberId) {
        return jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?")
                .param(memberId).query(Integer.class).single();
    }

    private int slotBooked(long merchantId, long locationId, LocalDate date, String slotStart) {
        return jdbc.sql("""
                SELECT booked FROM store_pickup_slot_booking
                WHERE merchant_id = ? AND location_id = ? AND slot_date = ? AND slot_start = ?
                """).params(merchantId, locationId, date, slotStart).query(Integer.class).single();
    }

    private static long nextSeq() {
        return SEQ.incrementAndGet();
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private record ProductIds(long hqProductId, long branchProductId, long hqSkuId, long branchSkuId) {
    }

    private record CustomerSession(long customerId, long memberId, String bearer) {
    }

    private record RaceOutcome(long customerId, int code, JsonNode data, String rawBody) {
    }
}
