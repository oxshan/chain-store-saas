package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.FulfillmentErrorCode;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.fulfillment.api.event.ShipmentCreatedEvent;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.api.event.OrderPaidEvent;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderAddressMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderAddress;
import com.chainstore.order.service.ExpressRefundService;
import com.chainstore.order.service.MallOrderActionService;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.OrderAutoCompleteService;
import com.chainstore.order.service.OrderAutoConfirmService;
import com.chainstore.order.service.OrderPaidFulfillmentService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** F14-2 集成测试：order-paid 自提核销码生成、自提核销并发与权限隔离、分包发货与并发防超发。 */
@Timeout(60)
class OrderFulfillmentIntegrationTest extends IntegrationTest {

    private static final AtomicLong SEQ = new AtomicLong(
            ThreadLocalRandom.current().nextLong(3_000_000L, 7_000_000L) * 1000);

    @Autowired OrderPaidFulfillmentService orderPaidFulfillmentService;
    @Autowired PickupCodeApi pickupCodeApi;
    @Autowired ShipmentApi shipmentApi;
    @Autowired OrderMapper orderMapper;
    @Autowired OrderAddressMapper orderAddressMapper;
    @Autowired ItemSnapshotMapper itemSnapshotMapper;
    @Autowired SnowflakeIdGenerator idGenerator;
    @Autowired OrderNoGenerator orderNoGenerator;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired OrderAfterSaleService afterSales;
    @Autowired ExpressRefundService expressRefunds;
    @Autowired MallOrderActionService actions;
    @Autowired OrderAutoConfirmService autoConfirm;
    @Autowired OrderAutoCompleteService autoComplete;
    @Autowired AfterSaleMapper sales;
    @Autowired AfterSaleItemMapper lines;
    @Autowired TransactionTemplate transactions;

    @Test
    void orderPaidGeneratesPickupCodeIdempotentlyAndRegistersSmsOutbox() {
        long merchantId = newMerchant();
        long storeId = newStore(merchantId, "静安自提店");
        long customerId = newCustomer("13811112222", "小明");
        LocalDate tomorrow = LocalDate.now(clock).plusDays(1);
        PaidOrderFixture order = createPaidOrder(
                merchantId, storeId, storeId, customerId, OrderFulfillmentType.PICKUP, 2,
                tomorrow, LocalTime.of(14, 0), LocalTime.of(15, 0), null);

        OrderPaidEvent event = new OrderPaidEvent(merchantId, order.payId(), order.payNo(), LocalDateTime.now(clock));
        orderPaidFulfillmentService.handleOrderPaid(event);
        // 重复消费应幂等，不重复生成核销码与短信 outbox
        orderPaidFulfillmentService.handleOrderPaid(event);

        PickupCodeDTO code = MerchantContext.callAs(merchantId,
                () -> pickupCodeApi.findByShopOrderId(order.shopId()).orElseThrow());
        assertThat(code.getCode()).matches("^\\d{12}$");
        assertThat(code.getLocationId()).isEqualTo(storeId);

        long codeCount = jdbc.sql("SELECT COUNT(*) FROM ful_pickup_code WHERE merchant_id = ? AND shop_order_id = ?")
                .params(merchantId, order.shopId()).query(Long.class).single();
        assertThat(codeCount).isEqualTo(1L);

        long paidSmsCount = jdbc.sql(
                "SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic = 'notification-sms' AND msg_key = ?")
                .params(merchantId, "pickup-paid:" + order.shopNo()).query(Long.class).single();
        long remindSmsCount = jdbc.sql(
                "SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic = 'notification-sms' AND msg_key = ?")
                .params(merchantId, "pickup-remind:" + order.shopNo()).query(Long.class).single();
        assertThat(paidSmsCount).isEqualTo(1L);
        assertThat(remindSmsCount).isEqualTo(1L);

        String paidPayload = jdbc.sql(
                "SELECT payload FROM sys_mq_outbox WHERE merchant_id = ? AND topic = 'notification-sms' AND msg_key = ?")
                .params(merchantId, "pickup-paid:" + order.shopNo()).query(String.class).single();
        assertThat(paidPayload).contains("13811112222").contains(code.getCode()).contains("静安自提店");
    }

    @Test
    void pickupPreviewConcurrentVerifyCrossStoreAndMerchantIsolationAndRecords() throws Exception {
        long merchantA = newMerchant();
        long merchantB = newMerchant();
        long store1 = newStore(merchantA, "静安门店");
        long store2 = newStore(merchantA, "徐汇门店");
        long customerId = newCustomer("13822223333", "小红");

        String clerkStore1 = staffToken(merchantA, "CLERK", store1);
        String clerkStore2 = staffToken(merchantA, "CLERK", store2);
        String ownerMerchantB = merchantToken(merchantB);

        // 预约时段设为明天，当前核销应触发 outsidePickupSlot=true 弱提示但允许核销
        LocalDate tomorrow = LocalDate.now(clock).plusDays(1);
        PaidOrderFixture order = createPaidOrder(
                merchantA, store1, store1, customerId, OrderFulfillmentType.PICKUP, 2,
                tomorrow, LocalTime.of(10, 0), LocalTime.of(11, 0), null);
        orderPaidFulfillmentService.handleOrderPaid(
                new OrderPaidEvent(merchantA, order.payId(), order.payNo(), LocalDateTime.now(clock)));

        String code = MerchantContext.callAs(merchantA,
                () -> pickupCodeApi.findByShopOrderId(order.shopId()).orElseThrow().getCode());

        // 1. 本店店员预览成功，带脱敏手机号与 outsidePickupSlot=true
        mvc.perform(get("/api/merchant/v1/pickups/{code}", code)
                        .header("Authorization", clerkStore1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.code").value(code))
                .andExpect(jsonPath("$.data.shopOrderNo").value(order.shopNo()))
                .andExpect(jsonPath("$.data.outsidePickupSlot").value(true))
                .andExpect(jsonPath("$.data.outsidePickupSlotTip").isNotEmpty())
                .andExpect(jsonPath("$.data.customerMaskedPhone").value("138****3333"))
                .andExpect(jsonPath("$.data.items.length()").value(1));

        // 2. 跨门店店员预览和核销均返回 403
        mvc.perform(get("/api/merchant/v1/pickups/{code}", code)
                        .header("Authorization", clerkStore2))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/merchant/v1/pickups/verify")
                        .header("Authorization", clerkStore2)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"%s\"}".formatted(code)))
                .andExpect(status().isForbidden());

        // 3. 跨商户 B 访问按不存在处理（173002）
        mvc.perform(get("/api/merchant/v1/pickups/{code}", code)
                        .header("Authorization", ownerMerchantB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(FulfillmentErrorCode.PICKUP_CODE_NOT_FOUND.code()));

        // 4. 双线程并发核销同一码：仅 1 次成功，另 1 次返回 PICKUP_CODE_ALREADY_USED，无 500
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CyclicBarrier barrier = new CyclicBarrier(2);
            Callable<JsonNode> task = () -> {
                barrier.await(10, TimeUnit.SECONDS);
                MvcResult res = mvc.perform(post("/api/merchant/v1/pickups/verify")
                                .header("Authorization", clerkStore1)
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"code\":\"%s\"}".formatted(code)))
                        .andExpect(status().isOk())
                        .andReturn();
                return json.readTree(res.getResponse().getContentAsString());
            };
            Future<JsonNode> f1 = pool.submit(task);
            Future<JsonNode> f2 = pool.submit(task);
            List<Integer> codes = List.of(
                    f1.get(20, TimeUnit.SECONDS).get("code").asInt(),
                    f2.get(20, TimeUnit.SECONDS).get("code").asInt());
            assertThat(codes).containsExactlyInAnyOrder(0, FulfillmentErrorCode.PICKUP_CODE_ALREADY_USED.code());
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }

        // 5. 校验三级订单均已推进为 RECEIVED 且记录了 PICKUP_VERIFY 与核销短信 outbox
        MerchantContext.runAs(merchantA, () -> {
            Order shopAfter = orderMapper.selectShopOrderByIdOnly(order.shopId());
            Order payAfter = orderMapper.selectPayOrderById(order.payId());
            List<Order> itemsAfter = orderMapper.selectItemsByShopId(order.shopId(), store1);
            assertThat(shopAfter.getStatus()).isEqualTo(OrderStatus.RECEIVED);
            assertThat(shopAfter.getReceiveType()).isEqualTo("PICKUP_VERIFY");
            assertThat(shopAfter.getExpiredAt()).isNotNull();
            assertThat(payAfter.getStatus()).isEqualTo(OrderStatus.RECEIVED);
            assertThat(itemsAfter).allSatisfy(it -> assertThat(it.getStatus()).isEqualTo(OrderStatus.RECEIVED));
        });
        long verifiedSmsCount = jdbc.sql(
                "SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic = 'notification-sms' AND msg_key = ?")
                .params(merchantA, "pickup-verified:" + order.shopNo()).query(Long.class).single();
        assertThat(verifiedSmsCount).isEqualTo(1L);

        // 6. 核销记录分页查询与门店/商户隔离
        mvc.perform(get("/api/merchant/v1/pickups/records")
                        .header("Authorization", clerkStore1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].shopOrderNo").value(order.shopNo()))
                .andExpect(jsonPath("$.data.list[0].pickupLocationName").value("静安门店"));

        mvc.perform(get("/api/merchant/v1/pickups/records")
                        .header("Authorization", clerkStore2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(0));

        mvc.perform(get("/api/merchant/v1/pickups/records")
                        .param("locationId", String.valueOf(store1))
                        .header("Authorization", clerkStore2))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/merchant/v1/pickups/records")
                        .header("Authorization", ownerMerchantB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void splitShipmentConcurrentOvershipGuardOutboxAndIsolation() throws Exception {
        long merchantA = newMerchant();
        long merchantB = newMerchant();
        long store1 = newStore(merchantA, "发货仓1");
        long store2 = newStore(merchantA, "发货仓2");
        long customerId = newCustomer("13833334444", "小李");

        String managerStore1 = staffToken(merchantA, "STORE_MANAGER", store1);
        String managerStore2 = staffToken(merchantA, "STORE_MANAGER", store2);
        String ownerMerchantB = merchantToken(merchantB);

        PaidOrderFixture order = createPaidOrder(
                merchantA, store1, null, customerId, OrderFulfillmentType.EXPRESS, 3,
                null, null, null, "13944445555");

        String ship1Body = """
                {"companyCode":"SF","waybillNo":"SF20260001","items":[{"itemOrderId":"%d","quantity":1}]}
                """.formatted(order.itemId());

        // 1. 跨门店店长返回 403；跨商户返回 ORDER_NOT_FOUND
        mvc.perform(post("/api/merchant/v1/orders/{shopOrderId}/shipments", order.shopId())
                        .header("Authorization", managerStore2)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ship1Body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/merchant/v1/orders/{shopOrderId}/shipments", order.shopId())
                        .header("Authorization", ownerMerchantB)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ship1Body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(OrderErrorCode.ORDER_NOT_FOUND.code()));

        // 2. 第一次发货 1/3 件 → PAID + PARTIAL_SHIPPED，包裹序号 1
        MvcResult firstRes = mvc.perform(post("/api/merchant/v1/orders/{shopOrderId}/shipments", order.shopId())
                        .header("Authorization", managerStore1)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ship1Body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.packageSeq").value(1))
                .andExpect(jsonPath("$.data.allShipped").value(false))
                .andExpect(jsonPath("$.data.orderStatus").value("PAID"))
                .andExpect(jsonPath("$.data.statusEx").value("PARTIAL_SHIPPED"))
                .andReturn();
        long shipment1Id = Long.parseLong(
                json.readTree(firstRes.getResponse().getContentAsString()).get("data").get("shipmentId").asString());

        // 3. 超发 3 件（仅剩 2 件）→ SHIPMENT_QUANTITY_EXCEEDED
        String overBody = """
                {"companyCode":"YTO","waybillNo":"YTO999","items":[{"itemOrderId":"%d","quantity":3}]}
                """.formatted(order.itemId());
        mvc.perform(post("/api/merchant/v1/orders/{shopOrderId}/shipments", order.shopId())
                        .header("Authorization", managerStore1)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(overBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(OrderErrorCode.SHIPMENT_QUANTITY_EXCEEDED.code()));

        // 4. 双线程并发补发剩余 2 件：仅 1 次成功，另 1 次被拒绝，无 500
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<JsonNode> concurrentResults = new ArrayList<>();
        try {
            CyclicBarrier barrier = new CyclicBarrier(2);
            Callable<JsonNode> task = () -> {
                barrier.await(10, TimeUnit.SECONDS);
                String body = """
                        {"companyCode":"YTO","waybillNo":"YTO%s","items":[{"itemOrderId":"%d","quantity":2}]}
                        """.formatted(UUID.randomUUID().toString().substring(0, 8), order.itemId());
                MvcResult res = mvc.perform(post("/api/merchant/v1/orders/{shopOrderId}/shipments", order.shopId())
                                .header("Authorization", managerStore1)
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                        .andExpect(status().isOk())
                        .andReturn();
                return json.readTree(res.getResponse().getContentAsString());
            };
            Future<JsonNode> f1 = pool.submit(task);
            Future<JsonNode> f2 = pool.submit(task);
            concurrentResults.add(f1.get(20, TimeUnit.SECONDS));
            concurrentResults.add(f2.get(20, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }

        List<JsonNode> winners = concurrentResults.stream().filter(n -> n.get("code").asInt() == 0).toList();
        List<JsonNode> losers = concurrentResults.stream().filter(n -> n.get("code").asInt() != 0).toList();
        assertThat(winners).hasSize(1);
        assertThat(losers).hasSize(1);
        assertThat(losers.getFirst().get("code").asInt()).isIn(
                OrderErrorCode.ORDER_NOT_SHIPPABLE.code(), OrderErrorCode.SHIPMENT_QUANTITY_EXCEEDED.code());

        JsonNode winnerData = winners.getFirst().get("data");
        assertThat(winnerData.get("packageSeq").asInt()).isEqualTo(2);
        assertThat(winnerData.get("allShipped").asBoolean()).isTrue();
        assertThat(winnerData.get("orderStatus").asString()).isEqualTo("SHIPPED");
        long shipment2Id = Long.parseLong(winnerData.get("shipmentId").asString());

        // 5. 校验三级订单状态、2 条包裹、2 条 shipment-created outbox、2 条发货短信 outbox
        MerchantContext.runAs(merchantA, () -> {
            Order shopAfter = orderMapper.selectShopOrderByIdOnly(order.shopId());
            Order payAfter = orderMapper.selectPayOrderById(order.payId());
            assertThat(shopAfter.getStatus()).isEqualTo(OrderStatus.SHIPPED);
            assertThat(shopAfter.getStatusEx()).isNull();
            assertThat(shopAfter.getExpiredAt()).isNotNull();
            assertThat(payAfter.getStatus()).isEqualTo(OrderStatus.SHIPPED);
            assertThat(shipmentApi.listByShopOrderId(order.shopId())).hasSize(2);
        });

        for (long sid : List.of(shipment1Id, shipment2Id)) {
            long eventCount = jdbc.sql(
                    "SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ? AND msg_key = ?")
                    .params(merchantA, ShipmentCreatedEvent.TOPIC, ShipmentCreatedEvent.TOPIC + ":" + sid)
                    .query(Long.class).single();
            long smsCount = jdbc.sql(
                    "SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic = 'notification-sms' AND msg_key = ?")
                    .params(merchantA, "express-shipped:" + sid)
                    .query(Long.class).single();
            assertThat(eventCount).isEqualTo(1L);
            assertThat(smsCount).isEqualTo(1L);
        }
    }

    @Test
    void pendingRefundOnlyBlocksCompletionAndReturnsDoNotReduceShipmentTarget() {
        var fixture = fixture(OrderFulfillmentType.EXPRESS, 4);
        long item = fixture.order().itemId();
        assertThat(fulfill(fixture, item, 1)).isZero();
        reserve(fixture, item, AfterSaleType.RETURN_REFUND, AfterSaleStatus.REFUNDED, 2000);
        reserve(fixture, item, AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDED, 2000);
        long pending = reserve(fixture, item, AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDING, 2000);
        assertThat(fulfill(fixture, item, 2)).isEqualTo(OrderErrorCode.SHIPMENT_QUANTITY_EXCEEDED.code());
        assertThat(fulfill(fixture, item, 1)).isZero();
        assertThat(fulfill(fixture, item, 1)).isEqualTo(OrderErrorCode.SHIPMENT_QUANTITY_EXCEEDED.code());
        assertThat(shipped(fixture)).containsExactlyEntriesOf(Map.of(item, 2));
        assertPartial(fixture);
        release(fixture, pending, AfterSaleStatus.REFUNDED);
        assertShipped(fixture);
    }

    @Test
    void twoBoughtOneRefundedOneShippedCompletesInEitherOrder() {
        for (boolean refundFirst : List.of(true, false)) {
            var fixture = fixture(OrderFulfillmentType.EXPRESS, 2);
            long item = fixture.order().itemId();
            if (refundFirst) {
                reserve(fixture, item, AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDED, 2000);
            }
            assertThat(fulfill(fixture, item, 1)).isZero();
            if (!refundFirst) {
                long pending = reserve(fixture, item, AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDING, 2000);
                release(fixture, pending, AfterSaleStatus.REFUNDED);
            }
            assertThat(fulfill(fixture, item, 1)).isEqualTo(OrderErrorCode.ORDER_NOT_SHIPPABLE.code());
            assertThat(shipped(fixture)).containsExactlyEntriesOf(Map.of(item, 1));
            assertShipped(fixture);
        }
    }

    private void assertShipped(GuardFixture fixture) {
        MerchantContext.runAs(fixture.merchant(), () -> {
            var order = fixture.order();
            Order shop = orderMapper.selectShopOrderByIdOnly(order.shopId());
            Order pay = orderMapper.selectPayOrderById(order.payId());
            Order item = orderMapper.selectItemOrderById(order.itemId(), fixture.store());
            assertThat(List.of(item, shop, pay)).extracting(Order::getStatus).containsOnly(OrderStatus.SHIPPED);
            assertThat(List.of(item, shop, pay)).extracting(Order::getStatusEx).containsOnlyNulls();
            assertThat(shop.getExpiredAt()).isEqualTo(shop.getShipTime().plusDays(7));
            assertThat(pay.getExpiredAt()).isEqualTo(shop.getExpiredAt());
        });
    }

    @Test
    void refundOfFreeLineLeavesOtherLineShippableAndMixedPackageAtomic() throws Exception {
        var fixture = fixture(OrderFulfillmentType.EXPRESS, 1);
        long item = fixture.order().itemId();
        long free = addFreeItem(fixture);
        reserve(fixture, free, AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDED, 0);
        String mixed = """
                {"itemOrderId":"%d","quantity":1},{"itemOrderId":"%d","quantity":1}
                """.formatted(item, free);
        assertThat(ship(fixture, mixed)).isEqualTo(OrderErrorCode.SHIPMENT_QUANTITY_EXCEEDED.code());
        assertNoFulfillment(fixture);
        assertThat(fulfill(fixture, item, 1)).isZero();
        assertThat(shipped(fixture)).containsExactlyEntriesOf(Map.of(item, 1));
        assertShipped(fixture);
        assertClosed(fixture, free);
    }

    @ParameterizedTest
    @CsvSource({"true,true", "false,false", "true,false", "false,true"})
    void mixedOrderSkipsClosedItemThroughReceiptAndCompletion(boolean refundFirst, boolean automatic) {
        var fixture = fixture(OrderFulfillmentType.EXPRESS, 1);
        var order = fixture.order();
        long free = addFreeItem(fixture);
        long pending = reserve(fixture, free, AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDING, 0);
        if (refundFirst) {
            release(fixture, pending, AfterSaleStatus.REFUNDED);
        }
        assertThat(fulfill(fixture, order.itemId(), 1)).isZero();
        if (!refundFirst) {
            assertPartial(fixture);
            release(fixture, pending, AfterSaleStatus.REFUNDED);
        }
        assertShipped(fixture);
        assertClosed(fixture, free);
        MerchantContext.runAs(fixture.merchant(), () -> {
            var snapshot = orderMapper.selectShopOrderByIdOnly(order.shopId());
            transactions.executeWithoutResult(transaction ->
                    expressRefunds.reconcileAfterRefund(order.shopId(), fixture.store(), fixture.customer()));
            var replay = orderMapper.selectShopOrderByIdOnly(order.shopId());
            assertThat(replay.getVersion()).isEqualTo(snapshot.getVersion());
            assertThat(replay.getExpiredAt()).isEqualTo(snapshot.getExpiredAt());
            if (automatic) {
                expire(order.shopId());
                assertThat(autoConfirm.autoConfirmIfExpired(order.shopId())).isTrue();
            } else {
                actions.confirmReceive(order.shopId(), fixture.customer());
            }
            assertThat(orderMapper.selectPayOrderById(order.payId()).getStatus()).isEqualTo(OrderStatus.RECEIVED);
            expire(order.shopId());
            assertThat(autoComplete.autoCompleteIfExpired(order.shopId())).isTrue();
            assertThat(orderMapper.selectPayOrderById(order.payId()).getStatus()).isEqualTo(OrderStatus.COMPLETED);
            assertThat(orderMapper.selectShopOrderByIdOnly(order.shopId()).getStatus()).isEqualTo(OrderStatus.COMPLETED);
            assertThat(orderMapper.selectItemOrderById(order.itemId(), fixture.store()).getStatus())
                    .isEqualTo(OrderStatus.COMPLETED);
        });
        assertClosed(fixture, free);
    }

    private void expire(long shopId) {
        assertThat(jdbc.sql("UPDATE ord_order SET expired_at = ? WHERE id = ?")
                .params(LocalDateTime.now(clock).minusDays(1), shopId).update()).isOne();
    }

    @Test
    void shipmentOfAnotherLineReconcilesEarlierPackageWithoutChangingItsTime() {
        var fixture = fixture(OrderFulfillmentType.EXPRESS, 2);
        long free = addFreeItem(fixture);
        var order = fixture.order();
        assertThat(fulfill(fixture, order.itemId(), 1)).isZero();
        LocalDateTime earlier = LocalDateTime.now(clock).minusDays(1).withNano(0);
        assertThat(jdbc.sql("UPDATE ful_shipment SET shipped_at = ? WHERE shop_order_id = ?")
                .params(earlier, order.shopId()).update()).isOne();
        reserve(fixture, order.itemId(), AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDED, 2000);
        assertThat(fulfill(fixture, free, 1)).isZero();
        assertShipped(fixture);
        MerchantContext.runAs(fixture.merchant(), () ->
                assertThat(orderMapper.selectItemOrderById(order.itemId(), fixture.store()).getShipTime())
                        .isEqualTo(earlier));
        assertThat(jdbc.sql("SELECT operator_type FROM ord_order_operate_log WHERE order_id = ? AND operate_type = 'SHIP'")
                .param(order.itemId()).query(String.class).single()).isEqualTo("SYSTEM");
    }

    @Test
    void alreadyClosedRefundedLineIsNotRewrittenOrLogged() {
        var fixture = fixture(OrderFulfillmentType.EXPRESS, 1);
        long free = addFreeItem(fixture);
        reserve(fixture, free, AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDED, 0);
        assertThat(jdbc.sql("UPDATE ord_order SET status = 'CLOSED', version = 9 WHERE id = ?")
                .param(free).update()).isOne();
        assertThat(fulfill(fixture, fixture.order().itemId(), 1)).isZero();
        assertShipped(fixture);
        assertThat(jdbc.sql("SELECT version FROM ord_order WHERE id = ? AND status = 'CLOSED'")
                .param(free).query(Integer.class).single()).isEqualTo(9);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order_operate_log WHERE order_id = ?")
                .param(free).query(Integer.class).single()).isZero();
    }

    @Test
    void pureRefundNeverShipsAndReconciliationRequiresTransactionAndOwner() {
        var fixture = fixture(OrderFulfillmentType.EXPRESS, 1);
        long shop = fixture.order().shopId();
        long pending = reserve(fixture, fixture.order().itemId(), AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDING, 2000);
        release(fixture, pending, AfterSaleStatus.REFUNDED);
        assertNoFulfillment(fixture);
        assertThatThrownBy(() -> MerchantContext.runAs(fixture.merchant(),
                () -> expressRefunds.reconcileAfterRefund(shop, fixture.store(), fixture.customer())))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertHidden(newMerchant(), shop, fixture.store(), fixture.customer());
        assertHidden(fixture.merchant(), shop, newStore(fixture.merchant(), "其他门店"), fixture.customer());
        assertHidden(fixture.merchant(), shop, fixture.store(), SEQ.incrementAndGet());
        assertNoFulfillment(fixture);
    }

    private void assertHidden(long merchant, long shop, long store, long customer) {
        assertThatThrownBy(() -> MerchantContext.runAs(merchant, () -> transactions.executeWithoutResult(transaction ->
                expressRefunds.reconcileAfterRefund(shop, store, customer))))
                .isInstanceOfSatisfying(BizException.class,
                        failure -> assertThat(failure.errorCode()).isEqualTo(OrderErrorCode.ORDER_NOT_FOUND));
    }

    @ParameterizedTest
    @CsvSource({"1,4", "5,7", "-1,7"})
    void refundUsesLastRealPackageAndEarlierAllSignedDeadline(int signedDays, int deadlineDays) {
        var fixture = fixture(OrderFulfillmentType.EXPRESS, 3);
        var order = fixture.order();
        long pending = reserve(fixture, order.itemId(), AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDING, 2000);
        assertThat(fulfill(fixture, order.itemId(), 1)).isZero();
        assertThat(fulfill(fixture, order.itemId(), 1)).isZero();
        LocalDateTime last = LocalDateTime.now(clock).minusDays(6).withNano(0);
        assertThat(jdbc.sql("""
                UPDATE ful_shipment SET shipped_at = ?, signed_at = ? WHERE shop_order_id = ? AND package_seq = 1
                """).params(last.minusDays(2), last.minusDays(1), order.shopId()).update()).isOne();
        assertThat(jdbc.sql("""
                UPDATE ful_shipment SET shipped_at = ?, signed_at = ? WHERE shop_order_id = ? AND package_seq = 2
                """).params(last, signedDays < 0 ? null : last.plusDays(signedDays), order.shopId()).update()).isOne();
        release(fixture, pending, AfterSaleStatus.REFUNDED);
        MerchantContext.runAs(fixture.merchant(), () -> {
            Order shop = orderMapper.selectShopOrderByIdOnly(order.shopId());
            Order pay = orderMapper.selectPayOrderById(order.payId());
            Order item = orderMapper.selectItemOrderById(order.itemId(), fixture.store());
            assertThat(List.of(item, shop, pay)).extracting(Order::getShipTime).containsOnly(last);
            assertThat(shop.getExpiredAt()).isEqualTo(last.plusDays(deadlineDays));
            assertThat(pay.getExpiredAt()).isEqualTo(shop.getExpiredAt());
            assertThat(shop.getStatusEx()).isEqualTo(deadlineDays < 7 ? "SIGNED_AUTO_CONFIRM" : null);
            transactions.executeWithoutResult(transaction ->
                    expressRefunds.reconcileAfterRefund(order.shopId(), fixture.store(), fixture.customer()));
            assertThat(orderMapper.selectShopOrderByIdOnly(order.shopId()).getExpiredAt()).isEqualTo(shop.getExpiredAt());
            assertThat(jdbc.sql("""
                    SELECT COUNT(*) FROM ord_order_operate_log WHERE order_id = ? AND operate_type = 'SIGNED_SHORTEN_CONFIRM'
                    """).param(order.shopId()).query(Integer.class).single()).isEqualTo(deadlineDays < 7 ? 1 : 0);
        });
    }

    @Test
    void rollbackRestoresPendingRefundPartialShipmentAndLogs() {
        var fixture = fixture(OrderFulfillmentType.EXPRESS, 1);
        long free = addFreeItem(fixture);
        long pending = reserve(fixture, free, AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDING, 0);
        assertThat(fulfill(fixture, fixture.order().itemId(), 1)).isZero();
        transactions.executeWithoutResult(transaction -> {
            release(fixture, pending, AfterSaleStatus.REFUNDED);
            assertClosed(fixture, free);
            assertShipped(fixture);
            transaction.setRollbackOnly();
        });
        assertPartial(fixture);
        assertThat(jdbc.sql("SELECT status FROM ord_after_sale WHERE id = ?")
                .param(pending).query(String.class).single()).isEqualTo("REFUNDING");
        assertThat(jdbc.sql("SELECT status FROM ord_order WHERE id = ?").param(free).query(String.class).single())
                .isEqualTo("PAID");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order_operate_log WHERE merchant_id = ? AND operator_type = 'SYSTEM'")
                .param(fixture.merchant()).query(Integer.class).single()).isZero();
        release(fixture, pending, AfterSaleStatus.REFUNDED);
        assertClosed(fixture, free);
        assertShipped(fixture);
    }

    @Test
    void lastShipmentAndRefundSuccessSerializeWithoutDuplicateAdvancement() throws Exception {
        var fixture = fixture(OrderFulfillmentType.EXPRESS, 2);
        var order = fixture.order();
        long pending = reserve(fixture, order.itemId(), AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDING, 2000);
        var pool = Executors.newFixedThreadPool(2);
        var barrier = new CyclicBarrier(2);
        try {
            var refund = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                release(fixture, pending, AfterSaleStatus.REFUNDED);
                return true;
            });
            var shipment = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return fulfill(fixture, order.itemId(), 1);
            });
            assertThat(shipment.get(15, TimeUnit.SECONDS)).isZero();
            assertThat(refund.get(15, TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        assertShipped(fixture);
        assertThat(jdbc.sql("SELECT order_id FROM ord_order_operate_log WHERE merchant_id = ? AND operate_type = 'SHIP'")
                .param(fixture.merchant()).query(Long.class).list())
                .containsExactlyInAnyOrder(order.itemId(), order.shopId(), order.payId());
        assertThat(shipped(fixture)).containsExactlyEntriesOf(Map.of(order.itemId(), 1));
    }

    private void assertClosed(GuardFixture fixture, long id) {
        Order item = MerchantContext.callAs(fixture.merchant(),
                () -> orderMapper.selectItemOrderById(id, fixture.store()));
        assertThat(item.getStatus()).isEqualTo(OrderStatus.CLOSED);
        assertThat(item.getReverseStatus()).isEqualTo("REFUNDED");
        assertThat(item.getShipTime()).isNull();
        assertThat(item.getReceiveTime()).isNull();
        assertThat(jdbc.sql("SELECT operate_type FROM ord_order_operate_log WHERE order_id = ? AND operator_type = 'SYSTEM'")
                .param(id).query(String.class).list()).containsExactly("CLOSE");
    }

    @Test
    void rejectedReturnDoesNotDoubleCountAndCancelledReservationReleasesShipment() throws Exception {
        var fixture = fixture(OrderFulfillmentType.EXPRESS, 2);
        long item = fixture.order().itemId();
        assertThat(fulfill(fixture, item, 1)).isZero();
        long returned = reserve(fixture, item, AfterSaleType.RETURN_REFUND, AfterSaleStatus.PENDING_REVIEW, 2000);
        release(fixture, returned, AfterSaleStatus.REJECTED);
        long pending = reserve(fixture, item, AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDING, 2000);
        assertThat(fulfill(fixture, item, 1)).isEqualTo(OrderErrorCode.SHIPMENT_QUANTITY_EXCEEDED.code());
        release(fixture, pending, AfterSaleStatus.CANCELLED);
        assertThat(fulfill(fixture, item, 1)).isZero();
        assertThat(shipped(fixture)).containsExactlyEntriesOf(Map.of(item, 2));
    }

    @Test
    void inconsistentShipmentHistoryFailsBeforeCreatingPackage() throws Exception {
        var fixture = fixture(OrderFulfillmentType.EXPRESS, 2);
        long item = fixture.order().itemId();
        reserve(fixture, item, AfterSaleType.RETURN_REFUND, AfterSaleStatus.PENDING_REVIEW, 2000);
        assertThat(fulfill(fixture, item, 1)).isEqualTo(OrderErrorCode.ORDER_STATUS_CONFLICT.code());
        assertNoFulfillment(fixture);
    }

    @Test
    void detectsOverlappingRefundAndShipmentEvenWhenOrderRemainsPaid() {
        var fixture = fixture(OrderFulfillmentType.EXPRESS, 2);
        long item = fixture.order().itemId();
        assertThat(fulfill(fixture, item, 1)).isZero();
        reserve(fixture, item, AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDED, 2000);
        reserve(fixture, item, AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDING, 2000);
        assertThat(fulfill(fixture, item, 1)).isEqualTo(OrderErrorCode.ORDER_STATUS_CONFLICT.code());
        assertThat(shipped(fixture)).containsExactlyEntriesOf(Map.of(item, 1));
        assertPartial(fixture);
    }

    @Test
    void pickupRejectsPartialRefundAndFullyRefundedFreeLineWithoutConsumingCode() throws Exception {
        for (boolean freeLine : List.of(false, true)) {
            var fixture = fixture(OrderFulfillmentType.PICKUP, 2);
            long item = freeLine ? addFreeItem(fixture) : fixture.order().itemId();
            reserve(fixture, item, AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDED, freeLine ? 0 : 2000);
            assertThat(fulfill(fixture, item, 1)).isEqualTo(OrderErrorCode.ORDER_NOT_VERIFIABLE.code());
            assertNoFulfillment(fixture);
        }
    }

    @Test
    void pickupCanRetryAfterCancellationAndChecksScopeBeforeHistory() throws Exception {
        var fixture = fixture(OrderFulfillmentType.PICKUP, 1);
        long item = fixture.order().itemId();
        long saleId = reserve(fixture, item, AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDING, 2000);
        assertThat(verify(fixture, merchantToken(newMerchant()))).isEqualTo(FulfillmentErrorCode.PICKUP_CODE_NOT_FOUND.code());
        String otherStore = staffToken(fixture.merchant(), "CLERK", newStore(fixture.merchant(), "别店"));
        mvc.perform(post("/api/merchant/v1/pickups/verify").header("Authorization", otherStore)
                        .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"%s\"}".formatted(fixture.code())))
                .andExpect(status().isForbidden());
        assertThat(fulfill(fixture, item, 1)).isEqualTo(OrderErrorCode.ORDER_NOT_VERIFIABLE.code());
        assertNoFulfillment(fixture);
        release(fixture, saleId, AfterSaleStatus.CANCELLED);
        assertThat(fulfill(fixture, item, 1)).isZero();
        assertThat(fulfill(fixture, item, 1)).isEqualTo(FulfillmentErrorCode.PICKUP_CODE_ALREADY_USED.code());
    }

    @ParameterizedTest
    @CsvSource({"EXPRESS,true", "EXPRESS,false", "PICKUP,true", "PICKUP,false"})
    void sameLastUnitCannotBeReservedAndFulfilled(OrderFulfillmentType type, boolean reservationFirst) throws Exception {
        boolean express = type == OrderFulfillmentType.EXPRESS;
        var fixture = fixture(type, express ? 2 : 1);
        long item = fixture.order().itemId();
        if (express) {
            reserve(fixture, item, AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDED, 2000);
        }
        var pool = Executors.newSingleThreadExecutor();
        var started = new CountDownLatch(1);
        try {
            Future<Integer> contender = transactions.execute(transaction -> {
                if (reservationFirst) {
                    assertThat(tryReservation(fixture)).isZero();
                } else {
                    assertThat(fulfill(fixture, item, 1)).isZero();
                }
                var waiting = pool.submit(() -> {
                    started.countDown();
                    return reservationFirst ? fulfill(fixture, item, 1) : tryReservation(fixture);
                });
                try {
                    assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                    assertThatThrownBy(() -> waiting.get(250, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(interrupted);
                }
                return waiting;
            });
            int expected = type == OrderFulfillmentType.EXPRESS
                    ? OrderErrorCode.SHIPMENT_QUANTITY_EXCEEDED.code() : OrderErrorCode.ORDER_NOT_VERIFIABLE.code();
            assertThat(contender.get(15, TimeUnit.SECONDS)).isEqualTo(reservationFirst ? expected : -1);
            assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_after_sale WHERE shop_order_id = ? AND status = 'REFUNDING'")
                    .param(fixture.order().shopId()).query(Integer.class).single()).isEqualTo(reservationFirst ? 1 : 0);
            if (reservationFirst) {
                assertNoFulfillment(fixture);
            } else if (type == OrderFulfillmentType.EXPRESS) {
                assertThat(shipped(fixture)).containsExactlyEntriesOf(Map.of(item, 1));
                assertShipped(fixture);
            } else {
                assertThat(pickup(fixture).getStatus()).isEqualTo(PickupCodeStatus.USED);
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    private int tryReservation(GuardFixture fixture) {
        return MerchantContext.callAs(fixture.merchant(), () -> transactions.execute(transaction -> {
            long shopId = fixture.order().shopId();
            var review = afterSales.lockAndReview(shopId, fixture.store(), fixture.customer());
            var shop = orderMapper.selectShopOrderByIdForUpdate(shopId);
            long item = fixture.order().itemId();
            var progress = review.getItems().get(item);
            int shipped = shipmentApi.sumShippedQtyByShopOrderId(shopId).getOrDefault(item, 0);
            if (shop.getStatus() != OrderStatus.PAID
                    || shipped + progress.getPendingQuantity() + progress.getRefundedQuantity() >= shop.getQuantity()) {
                return -1;
            }
            reserve(fixture, fixture.order().itemId(), AfterSaleType.REFUND_ONLY, AfterSaleStatus.REFUNDING, 2000);
            return 0;
        }));
    }

    private GuardFixture fixture(OrderFulfillmentType type, int quantity) {
        long merchant = newMerchant();
        long store = newStore(merchant, "履约门店");
        long customer = newCustomer("13855556666", "顾客");
        boolean pickup = type == OrderFulfillmentType.PICKUP;
        var order = createPaidOrder(merchant, store, pickup ? store : null, customer, type, quantity,
                null, null, null, pickup ? null : "13944445555");
        String code = null;
        if (pickup) {
            orderPaidFulfillmentService.handleOrderPaid(
                    new OrderPaidEvent(merchant, order.payId(), order.payNo(), LocalDateTime.now(clock)));
            code = MerchantContext.callAs(merchant,
                    () -> pickupCodeApi.findByShopOrderId(order.shopId()).orElseThrow().getCode());
        }
        return new GuardFixture(merchant, store, customer, order, staffToken(merchant, "STORE_MANAGER", store), code);
    }

    private long addFreeItem(GuardFixture fixture) {
        return MerchantContext.callAs(fixture.merchant(), () -> transactions.execute(transaction -> {
            var order = fixture.order();
            Order extra = orderMapper.selectItemOrderById(order.itemId(), fixture.store());
            extra.setId(idGenerator.nextId());
            extra.setOrderNo(orderNoGenerator.next());
            extra.setSkuId(SEQ.incrementAndGet());
            extra.setQuantity(1);
            extra.setGoodsAmount(2000L);
            extra.setPromotionAmount(2000L);
            extra.setPayAmount(0L);
            assertThat(orderMapper.insertItemOrder(extra)).isOne();
            assertThat(jdbc.sql("""
                    UPDATE ord_order SET quantity = quantity + 1, goods_amount = goods_amount + 2000,
                    promotion_amount = promotion_amount + 2000 WHERE id IN (?, ?)
                    """).params(order.shopId(), order.payId()).update()).isEqualTo(2);
            return extra.getId();
        }));
    }

    private long reserve(GuardFixture fixture, long item, AfterSaleType type, AfterSaleStatus status, long amount) {
        return MerchantContext.callAs(fixture.merchant(), () -> transactions.execute(transaction -> {
            long shop = fixture.order().shopId();
            afterSales.lockAndReview(shop, fixture.store(), fixture.customer());
            AfterSale sale = new AfterSale();
            sale.setId(idGenerator.nextId());
            sale.setShopOrderId(shop);
            sale.setLocationId(fixture.store());
            sale.setAfterSaleNo(orderNoGenerator.next());
            sale.setType(type);
            sale.setStatus(status);
            sale.setReason("测试售后");
            sale.setRefundAmount(amount);
            sale.setRefundPoints(0);
            sale.setCreatedAt(LocalDateTime.now(clock));
            assertThat(sales.insertForShop(sale, fixture.customer())).isOne();
            AfterSaleItem line = new AfterSaleItem();
            line.setId(idGenerator.nextId());
            line.setAfterSaleId(sale.getId());
            line.setItemOrderId(item);
            line.setQuantity(1);
            line.setRefundAmount(amount);
            line.setRefundPoints(0);
            line.setCreatedAt(sale.getCreatedAt());
            assertThat(lines.insertForShop(line, shop, fixture.store())).isOne();
            afterSales.synchronize(shop, fixture.store(), fixture.customer());
            return sale.getId();
        }));
    }

    private void release(GuardFixture fixture, long sale, AfterSaleStatus status) {
        MerchantContext.runAs(fixture.merchant(), () -> transactions.executeWithoutResult(transaction -> {
            long shop = fixture.order().shopId();
            afterSales.lockAndReview(shop, fixture.store(), fixture.customer());
            assertThat(jdbc.sql("UPDATE ord_after_sale SET status = ? WHERE id = ?")
                    .params(status.name(), sale).update()).isOne();
            afterSales.synchronize(shop, fixture.store(), fixture.customer());
            if (status == AfterSaleStatus.REFUNDED) {
                expressRefunds.reconcileAfterRefund(shop, fixture.store(), fixture.customer());
            }
        }));
    }

    private int fulfill(GuardFixture fixture, long item, int quantity) {
        try {
            return fixture.code() == null
                    ? ship(fixture, "{\"itemOrderId\":\"%d\",\"quantity\":%d}".formatted(item, quantity))
                    : verify(fixture, fixture.token());
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    private int ship(GuardFixture fixture, String items) throws Exception {
        String body = """
                {"companyCode":"SF","waybillNo":"SF%d","items":[%s]}
                """.formatted(SEQ.incrementAndGet(), items);
        var result = mvc.perform(post("/api/merchant/v1/orders/{shopOrderId}/shipments", fixture.order().shopId())
                        .header("Authorization", fixture.token()).header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("code").asInt();
    }

    private int verify(GuardFixture fixture, String token) throws Exception {
        var result = mvc.perform(post("/api/merchant/v1/pickups/verify")
                        .header("Authorization", token).header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"%s\"}".formatted(fixture.code())))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("code").asInt();
    }

    private Map<Long, Integer> shipped(GuardFixture fixture) {
        return MerchantContext.callAs(fixture.merchant(),
                () -> shipmentApi.sumShippedQtyByShopOrderId(fixture.order().shopId()));
    }

    private PickupCodeDTO pickup(GuardFixture fixture) {
        return MerchantContext.callAs(fixture.merchant(),
                () -> pickupCodeApi.findByShopOrderId(fixture.order().shopId()).orElseThrow());
    }

    private void assertPartial(GuardFixture fixture) {
        MerchantContext.runAs(fixture.merchant(), () -> {
            Order shop = orderMapper.selectShopOrderByIdOnly(fixture.order().shopId());
            assertThat(shop.getStatus()).isEqualTo(OrderStatus.PAID);
            assertThat(shop.getStatusEx()).isEqualTo("PARTIAL_SHIPPED");
            assertThat(shop.getExpiredAt()).isNull();
            assertThat(orderMapper.selectPayOrderById(fixture.order().payId()).getStatus()).isEqualTo(OrderStatus.PAID);
        });
    }

    private void assertNoFulfillment(GuardFixture fixture) {
        if (fixture.code() != null) {
            var code = pickup(fixture);
            assertThat(code.getStatus()).isEqualTo(PickupCodeStatus.UNUSED);
            assertThat(code.getVerifiedAt()).isNull();
            assertThat(code.getVerifiedBy()).isNull();
        }
        assertThat(shipped(fixture)).isEmpty();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ful_shipment WHERE shop_order_id = ?")
                .param(fixture.order().shopId()).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order_operate_log WHERE merchant_id = ?")
                .param(fixture.merchant()).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("""
                SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ?
                AND (topic = ? OR msg_key LIKE 'pickup-verified:%' OR msg_key LIKE 'express-shipped:%')
                """).params(fixture.merchant(), ShipmentCreatedEvent.TOPIC).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT status FROM ord_order WHERE merchant_id = ?")
                .param(fixture.merchant()).query(String.class).list()).hasSizeGreaterThanOrEqualTo(3).containsOnly("PAID");
    }

    private record GuardFixture(long merchant, long store, long customer, PaidOrderFixture order,
                                String token, String code) {
    }

    private final List<Long> createdMerchants = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanupOutbox() {
        for (Long merchantId : createdMerchants) {
            jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id = ?").param(merchantId).update();
        }
        createdMerchants.clear();
    }

    private long newMerchant() {
        long merchantId = SEQ.incrementAndGet();
        ensureMerchant(merchantId);
        createdMerchants.add(merchantId);
        return merchantId;
    }

    private long newStore(long merchantId, String name) {
        long id = SEQ.incrementAndGet();
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled, status, created_at, updated_at)
                VALUES (?, ?, 'STORE', 0, ?, ?, 1, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, merchantId, name, "S" + id).update();
        return id;
    }

    private long newCustomer(String phone, String nickname) {
        long id = SEQ.incrementAndGet();
        String uniquePhone = phone.substring(0, 3) + String.format("%08d", Math.abs(id) % 100_000_000L);
        // 保留指定手机号时优先用入参（先清掉冲突的测试行不存在）
        long exists = jdbc.sql("SELECT COUNT(*) FROM auth_customer WHERE phone = ?")
                .param(phone).query(Long.class).single();
        String actualPhone = exists == 0 ? phone : uniquePhone;
        jdbc.sql("""
                INSERT INTO auth_customer (id, phone, nickname, status, deleted, created_at, updated_at)
                VALUES (?, ?, ?, 'ACTIVE', 0, NOW(3), NOW(3))
                """).params(id, actualPhone, nickname).update();
        return id;
    }

    private String staffToken(long merchantId, String role, long... storeIds) {
        long staffId = SEQ.incrementAndGet();
        boolean all = "OWNER".equals(role) || "ADMIN".equals(role);
        jdbc.sql("""
                INSERT INTO auth_staff_account (id, phone, password_hash, name, status, created_at, updated_at)
                VALUES (?, ?, NULL, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(staffId, "f14-" + staffId, "测试员工" + staffId).update();
        jdbc.sql("""
                INSERT INTO auth_merchant_staff (id, merchant_id, account_id, role, all_locations, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(staffId, merchantId, staffId, role, all).update();
        for (long storeId : storeIds) {
            jdbc.sql("""
                    INSERT INTO auth_staff_location_relation (id, merchant_id, staff_id, location_id, created_at, updated_at)
                    VALUES (?, ?, ?, ?, NOW(3), NOW(3))
                    """).params(SEQ.incrementAndGet(), merchantId, staffId, storeId).update();
        }
        return "Bearer " + tokens.issue(LoginUser.merchant(staffId, merchantId, role));
    }

    private PaidOrderFixture createPaidOrder(
            long merchantId,
            long locationId,
            Long pickupLocationId,
            long customerId,
            OrderFulfillmentType fulfillmentType,
            int quantity,
            LocalDate pickupDate,
            LocalTime pickupSlotStart,
            LocalTime pickupSlotEnd,
            String shipToPhone) {
        return MerchantContext.callAs(merchantId, () -> {
            LocalDateTime now = LocalDateTime.now(clock);
            long memberId = SEQ.incrementAndGet();
            long payId = idGenerator.nextId();
            long shopId = idGenerator.nextId();
            long itemId = idGenerator.nextId();
            String payNo = orderNoGenerator.next();
            String shopNo = orderNoGenerator.next();
            String itemNo = orderNoGenerator.next();

            ItemSnapshot snap = ItemSnapshot.builder()
                    .md5(UUID.randomUUID().toString().replace("-", ""))
                    .title("测试精选商品")
                    .imageKey("img/test.png")
                    .specText("默认规格")
                    .specJson("{}")
                    .optionsJson("[]")
                    .originalPrice(2500L)
                    .price(2000L)
                    .sevenDayReturn(true)
                    .presaleLeadMinutes(0)
                    .detail("{}")
                    .build();
            snap.setId(idGenerator.nextId());
            snap.setCreatedAt(now);
            snap.setUpdatedAt(now);
            itemSnapshotMapper.insert(snap);

            long payAmount = 2000L * quantity;
            Order pay = new Order();
            pay.setId(payId);
            pay.setOrderNo(payNo);
            pay.setLevel(OrderLevel.PAY);
            pay.setCustomerId(customerId);
            pay.setMemberId(memberId);
            pay.setQuantity(quantity);
            pay.setGoodsAmount(payAmount);
            pay.setPromotionAmount(0L);
            pay.setPointsUsed(0);
            pay.setPointsAmount(0L);
            pay.setFreightAmount(0L);
            pay.setPayAmount(payAmount);
            pay.setStatus(OrderStatus.PAID);
            pay.setPayTime(now);
            pay.setPlatformType("H5");
            pay.setSource("MALL");
            pay.setCreatedAt(now);
            orderMapper.insertPayOrder(pay);

            Order shop = new Order();
            shop.setId(shopId);
            shop.setOrderNo(shopNo);
            shop.setLevel(OrderLevel.SHOP);
            shop.setParentOrderId(payId);
            shop.setPayOrderId(payId);
            shop.setCustomerId(customerId);
            shop.setMemberId(memberId);
            shop.setLocationId(locationId);
            shop.setPickupLocationId(pickupLocationId);
            shop.setFulfillmentType(fulfillmentType.name());
            shop.setQuantity(quantity);
            shop.setGoodsAmount(payAmount);
            shop.setPromotionAmount(0L);
            shop.setPointsUsed(0);
            shop.setPointsAmount(0L);
            shop.setFreightAmount(0L);
            shop.setPayAmount(payAmount);
            shop.setStatus(OrderStatus.PAID);
            shop.setPayTime(now);
            shop.setPickupDate(pickupDate);
            shop.setPickupSlotStart(pickupSlotStart);
            shop.setPickupSlotEnd(pickupSlotEnd);
            shop.setCreatedAt(now);
            orderMapper.insertShopOrder(shop);

            Order item = new Order();
            item.setId(itemId);
            item.setOrderNo(itemNo);
            item.setLevel(OrderLevel.ITEM);
            item.setParentOrderId(shopId);
            item.setPayOrderId(payId);
            item.setCustomerId(customerId);
            item.setMemberId(memberId);
            item.setLocationId(locationId);
            item.setFulfillmentType(fulfillmentType.name());
            item.setProductId(SEQ.incrementAndGet());
            item.setSkuId(SEQ.incrementAndGet());
            item.setSnapshotId(snap.getId());
            item.setQuantity(quantity);
            item.setGoodsAmount(payAmount);
            item.setPromotionAmount(0L);
            item.setPointsUsed(0);
            item.setPointsAmount(0L);
            item.setPayAmount(payAmount);
            item.setStatus(OrderStatus.PAID);
            item.setPayTime(now);
            item.setCreatedAt(now);
            orderMapper.insertItemOrder(item);

            if (shipToPhone != null) {
                OrderAddress address = new OrderAddress();
                address.setId(idGenerator.nextId());
                address.setOrderId(shopId);
                address.setAddressType("SHIP_TO");
                address.setName("收件人");
                address.setPhone(shipToPhone);
                address.setProvinceCode("310000");
                address.setCityCode("310100");
                address.setDistrictCode("310106");
                address.setProvince("上海市");
                address.setCity("上海市");
                address.setDistrict("静安区");
                address.setDetail("南京西路 100 号");
                address.setCreatedAt(now);
                orderAddressMapper.insertShopAddress(address, locationId);
            }

            return new PaidOrderFixture(payId, payNo, shopId, shopNo, itemId);
        });
    }

    private record PaidOrderFixture(long payId, String payNo, long shopId, String shopNo, long itemId) {
    }
}
