package com.chainstore.app.order;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.FulfillmentErrorCode;
import com.chainstore.fulfillment.api.LogisticsTracker;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.TrackNode;
import com.chainstore.fulfillment.api.TrackResult;
import com.chainstore.fulfillment.api.TrackSubscription;
import com.chainstore.fulfillment.api.dto.CreateDeliveryShipmentCmd;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemCmd;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * F16-2 C 端安全物流轨迹查询接口集成测试：
 * 本人查询、实时刷新入库（含异常态标识）、他顾客越权拒绝、跨订单包裹 ID 篡改拒绝、软删订单拒绝、跨商户隔离与未登录 401。
 */
@Timeout(60)
@Import(MallOrderShipmentTraceIntegrationTest.FakeTrackerConfig.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MallOrderShipmentTraceIntegrationTest extends IntegrationTest {

    private static final AtomicLong SEQ = new AtomicLong(
            ThreadLocalRandom.current().nextLong(5_000_000L, 6_500_000L) * 1000);

    static class FakeLogisticsTracker implements LogisticsTracker {
        final Map<String, TrackResult> queryResults = new ConcurrentHashMap<>();

        void reset() {
            queryResults.clear();
        }

        void stubQuery(String providerCode, String waybillNo, TrackResult result) {
            queryResults.put(providerCode + ":" + waybillNo, result);
        }

        @Override
        public void subscribe(TrackSubscription subscription) {
            // no-op in trace query test
        }

        @Override
        public Optional<TrackResult> query(String providerCompanyCode, String waybillNo, String phone) {
            return Optional.ofNullable(queryResults.get(providerCompanyCode + ":" + waybillNo));
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeTrackerConfig {
        @Bean
        @Primary
        FakeLogisticsTracker mallTraceFakeTracker() {
            return new FakeLogisticsTracker();
        }
    }

    @Autowired ShipmentApi shipmentApi;
    @Autowired OrderMapper orderMapper;
    @Autowired ItemSnapshotMapper itemSnapshotMapper;
    @Autowired SnowflakeIdGenerator idGenerator;
    @Autowired OrderNoGenerator orderNoGenerator;
    @Autowired TransactionTemplate txTemplate;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;
    @Autowired FakeLogisticsTracker fakeTracker;

    private final List<Long> createdMerchants = new CopyOnWriteArrayList<>();

    @BeforeEach
    void resetTracker() {
        fakeTracker.reset();
    }

    @AfterEach
    void cleanupOutbox() {
        for (Long merchantId : createdMerchants) {
            jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id = ?").param(merchantId).update();
        }
        createdMerchants.clear();
    }

    @Test
    void customerCanQueryAndRefreshOwnShipmentTracesAndCannotTamperOrCrossTenant() throws Exception {
        long merchantA = newMerchant();
        long merchantB = newMerchant();
        String shopA = shopCodeOf(merchantA);
        String shopB = shopCodeOf(merchantB);
        long storeA = newStore(merchantA, "静安烘焙总店");
        long storeB = newStore(merchantB, "徐汇分店");

        long customer1 = newCustomer(uniquePhone(), "买家甲");
        long customer2 = newCustomer(uniquePhone(), "买家乙");
        String token1 = "Bearer " + tokens.issue(LoginUser.customer(customer1));
        String token2 = "Bearer " + tokens.issue(LoginUser.customer(customer2));

        OrderFixture order1 = createExpressOrder(merchantA, storeA, customer1, true);
        OrderFixture order2 = createExpressOrder(merchantA, storeA, customer1, true);
        OrderFixture hiddenOrder = createExpressOrder(merchantA, storeA, customer1, false);
        OrderFixture merchantBOrder = createExpressOrder(merchantB, storeB, customer1, true);

        ShipmentDTO shipment1 = createShipment(merchantA, order1.shopId(), order1.itemId(), "SF", "F16MALL-001");
        ShipmentDTO shipment2 = createShipment(merchantA, order2.shopId(), order2.itemId(), "JD", "F16MALL-002");
        ShipmentDTO hiddenShipment = createShipment(merchantA, hiddenOrder.shopId(), hiddenOrder.itemId(), "SF", "F16MALL-003");
        createShipment(merchantB, merchantBOrder.shopId(), merchantBOrder.itemId(), "SF", "F16MALL-B01");

        // 1. 未登录 401
        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{shopOrderId}/shipments/{shipmentId}/traces",
                        shopA, order1.shopId(), shipment1.getId()))
                .andExpect(status().isUnauthorized());

        // 2. 本人查询初始空轨迹（refresh=false）
        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{shopOrderId}/shipments/{shipmentId}/traces",
                        shopA, order1.shopId(), shipment1.getId())
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.shipmentId").value(String.valueOf(shipment1.getId())))
                .andExpect(jsonPath("$.data.shopOrderId").value(String.valueOf(order1.shopId())))
                .andExpect(jsonPath("$.data.waybillNo").value("F16MALL-001"))
                .andExpect(jsonPath("$.data.traces").isArray())
                .andExpect(jsonPath("$.data.traces.length()").value(0));

        // 3. 本人触发实时刷新（refresh=true），写入轨迹并返回倒序时间线与异常标记
        fakeTracker.stubQuery("shunfeng", "F16MALL-001", new TrackResult(
                "shunfeng",
                "F16MALL-001",
                "6",
                false,
                List.of(
                        new TrackNode(
                                LocalDateTime.of(2026, 12, 16, 15, 30, 0),
                                "收件人联系不上，快件正在退回寄件人途中",
                                "退回",
                                "6",
                                "上海市静安区"),
                        new TrackNode(
                                LocalDateTime.of(2026, 12, 16, 9, 10, 0),
                                "顺丰速运已收取快件",
                                "揽收",
                                "1",
                                "上海市青浦区"))));

        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{shopOrderId}/shipments/{shipmentId}/traces",
                        shopA, order1.shopId(), shipment1.getId())
                        .param("refresh", "true")
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.trackState").value("6"))
                .andExpect(jsonPath("$.data.trackBasicState").value("6"))
                .andExpect(jsonPath("$.data.trackStateName").value("退回"))
                .andExpect(jsonPath("$.data.abnormal").value(true))
                .andExpect(jsonPath("$.data.traces.length()").value(2))
                .andExpect(jsonPath("$.data.traces[0].areaName").value("上海市静安区"))
                .andExpect(jsonPath("$.data.traces[0].context").value("收件人联系不上，快件正在退回寄件人途中"))
                .andExpect(jsonPath("$.data.traces[1].areaName").value("上海市青浦区"));

        // 4. 再次查询 refresh=false 能读到已入库的轨迹
        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{shopOrderId}/shipments/{shipmentId}/traces",
                        shopA, order1.shopId(), shipment1.getId())
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.traces.length()").value(2));

        // 5. 同商户其他顾客越权访问 -> ORDER_NOT_FOUND
        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{shopOrderId}/shipments/{shipmentId}/traces",
                        shopA, order1.shopId(), shipment1.getId())
                        .header("Authorization", token2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(OrderErrorCode.ORDER_NOT_FOUND.code()));

        // 6. 软删（visible=0）订单不可查询 -> ORDER_NOT_FOUND
        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{shopOrderId}/shipments/{shipmentId}/traces",
                        shopA, hiddenOrder.shopId(), hiddenShipment.getId())
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(OrderErrorCode.ORDER_NOT_FOUND.code()));

        // 7. 跨包裹 ID 篡改（order1 传 order2 的 shipmentId）-> SHIPMENT_NOT_FOUND
        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{shopOrderId}/shipments/{shipmentId}/traces",
                        shopA, order1.shopId(), shipment2.getId())
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(FulfillmentErrorCode.SHIPMENT_NOT_FOUND.code()));

        // 8. 跨商户隔离：用商户 B 的 shopCode 访问商户 A 的订单与包裹 -> ORDER_NOT_FOUND
        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{shopOrderId}/shipments/{shipmentId}/traces",
                        shopB, order1.shopId(), shipment1.getId())
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(OrderErrorCode.ORDER_NOT_FOUND.code()));
    }

    private long newMerchant() {
        long merchantId = SEQ.incrementAndGet();
        ensureMerchant(merchantId);
        createdMerchants.add(merchantId);
        return merchantId;
    }

    private String shopCodeOf(long merchantId) {
        return jdbc.sql("SELECT shop_code FROM plat_merchant WHERE id = ?")
                .param(merchantId)
                .query(String.class)
                .single();
    }

    private long newStore(long merchantId, String name) {
        long id = SEQ.incrementAndGet();
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled, status, created_at, updated_at)
                VALUES (?, ?, 'STORE', 0, ?, ?, 1, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, merchantId, name, "S" + id).update();
        return id;
    }

    private String uniquePhone() {
        long n = Math.abs(SEQ.incrementAndGet()) % 100_000_000L;
        return "138" + String.format("%08d", n);
    }

    private long newCustomer(String phone, String nickname) {
        long id = SEQ.incrementAndGet();
        jdbc.sql("""
                INSERT INTO auth_customer (id, phone, nickname, status, deleted, created_at, updated_at)
                VALUES (?, ?, ?, 'ACTIVE', 0, NOW(3), NOW(3))
                """).params(id, phone, nickname).update();
        return id;
    }

    private OrderFixture createExpressOrder(long merchantId, long locationId, long customerId, boolean visible) {
        return MerchantContext.callAs(merchantId, () -> {
            LocalDateTime now = LocalDateTime.now(clock);
            long memberId = SEQ.incrementAndGet();
            long payId = idGenerator.nextId();
            long shopId = idGenerator.nextId();
            long itemId = idGenerator.nextId();

            ItemSnapshot snap = ItemSnapshot.builder()
                    .md5(UUID.randomUUID().toString().replace("-", ""))
                    .title("测试烘焙礼盒")
                    .imageKey("img/test.png")
                    .specText("标准装")
                    .specJson("{}")
                    .optionsJson("[]")
                    .originalPrice(5800L)
                    .price(4800L)
                    .sevenDayReturn(true)
                    .presaleLeadMinutes(0)
                    .detail("{}")
                    .build();
            snap.setId(idGenerator.nextId());
            snap.setCreatedAt(now);
            snap.setUpdatedAt(now);
            itemSnapshotMapper.insert(snap);

            Order pay = new Order();
            pay.setId(payId);
            pay.setOrderNo(orderNoGenerator.next());
            pay.setLevel(OrderLevel.PAY);
            pay.setCustomerId(customerId);
            pay.setMemberId(memberId);
            pay.setQuantity(1);
            pay.setGoodsAmount(4800L);
            pay.setPromotionAmount(0L);
            pay.setPointsUsed(0);
            pay.setPointsAmount(0L);
            pay.setFreightAmount(0L);
            pay.setPayAmount(4800L);
            pay.setStatus(OrderStatus.SHIPPED);
            pay.setPayTime(now);
            pay.setPlatformType("H5");
            pay.setSource("MALL");
            pay.setCreatedAt(now);
            orderMapper.insertPayOrder(pay);

            Order shop = new Order();
            shop.setId(shopId);
            shop.setOrderNo(orderNoGenerator.next());
            shop.setLevel(OrderLevel.SHOP);
            shop.setParentOrderId(payId);
            shop.setPayOrderId(payId);
            shop.setCustomerId(customerId);
            shop.setMemberId(memberId);
            shop.setLocationId(locationId);
            shop.setFulfillmentType(OrderFulfillmentType.EXPRESS.name());
            shop.setQuantity(1);
            shop.setGoodsAmount(4800L);
            shop.setPromotionAmount(0L);
            shop.setPointsUsed(0);
            shop.setPointsAmount(0L);
            shop.setFreightAmount(0L);
            shop.setPayAmount(4800L);
            shop.setStatus(OrderStatus.SHIPPED);
            shop.setPayTime(now);
            shop.setCreatedAt(now);
            orderMapper.insertShopOrder(shop);

            Order item = new Order();
            item.setId(itemId);
            item.setOrderNo(orderNoGenerator.next());
            item.setLevel(OrderLevel.ITEM);
            item.setParentOrderId(shopId);
            item.setPayOrderId(payId);
            item.setCustomerId(customerId);
            item.setMemberId(memberId);
            item.setLocationId(locationId);
            item.setFulfillmentType(OrderFulfillmentType.EXPRESS.name());
            item.setProductId(SEQ.incrementAndGet());
            item.setSkuId(SEQ.incrementAndGet());
            item.setSnapshotId(snap.getId());
            item.setQuantity(1);
            item.setGoodsAmount(4800L);
            item.setPromotionAmount(0L);
            item.setPointsUsed(0);
            item.setPointsAmount(0L);
            item.setPayAmount(4800L);
            item.setStatus(OrderStatus.SHIPPED);
            item.setPayTime(now);
            item.setCreatedAt(now);
            orderMapper.insertItemOrder(item);

            if (!visible) {
                jdbc.sql("UPDATE ord_order SET visible = 0 WHERE id = ?").param(shopId).update();
            }

            return new OrderFixture(shopId, itemId);
        });
    }

    private ShipmentDTO createShipment(
            long merchantId, long shopOrderId, long itemOrderId, String companyCode, String waybillNo) {
        return MerchantContext.callAs(merchantId, () -> txTemplate.execute(status -> shipmentApi.createDeliveryShipment(
                new CreateDeliveryShipmentCmd(
                        shopOrderId,
                        companyCode,
                        waybillNo,
                        99L,
                        List.of(new ShipmentItemCmd(itemOrderId, 1))))));
    }

    private record OrderFixture(long shopId, long itemId) {
    }
}
