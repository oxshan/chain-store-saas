package com.chainstore.app.order;

import static com.chainstore.common.tenant.MerchantContext.runAs;
import static com.chainstore.order.api.OrderErrorCode.ORDER_CANCEL_NOT_ALLOWED;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_EXPIRED;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.api.dto.OrderStatus.CANCELED;
import static com.chainstore.order.api.dto.OrderStatus.CREATED;
import static com.chainstore.order.api.dto.OrderStatus.PAID;
import static com.chainstore.order.enums.OrderLevel.ITEM;
import static com.chainstore.order.enums.OrderLevel.PAY;
import static com.chainstore.order.enums.OrderLevel.SHOP;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.ErrorCode;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.marketing.api.MemberCouponApi;
import com.chainstore.member.api.MemberErrorCode;
import com.chainstore.member.api.PointsApi;
import com.chainstore.order.api.OrderLifecycleApi;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.store.api.PickupSlotApi;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Timeout(40)
class OrderCancelIntegrationTest extends IntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-12-16T04:00:00.123Z"), ZoneId.of("Asia/Shanghai"));
        }
    }

    private static final AtomicLong MERCHANTS = new AtomicLong(11474000L);
    private final long merchant = MERCHANTS.incrementAndGet();
    private final long customer = merchant * 100;
    private final long member = customer + 1;
    private final long coupon = customer + 2;
    private final long warehouse = customer + 3;
    private final long store = customer + 4;
    private final long sku = customer + 5;
    private final long hqSku = customer + 6;

    @Autowired OrderLifecycleApi lifecycle;
    @Autowired OrderMapper orders;
    @Autowired OrderOperateLogMapper logs;
    @Autowired ItemSnapshotMapper snapshots;
    @Autowired StockApi stock;
    @Autowired PickupSlotApi slots;
    @Autowired MemberCouponApi coupons;
    @Autowired PointsApi points;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired JsonMapper json;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate transactions;

    private Order pay;
    private Order shop;
    private final List<Order> items = new ArrayList<>();

    @Test
    void buyerIdentityComesFromLoginAndReplayIsScopedToCallerAndShop() throws Exception {
        prepare(now().plusMinutes(15), false);
        String path = path(merchant, pay.getId());
        mvc.perform(post(path).header("Idempotency-Key", "cancel-123")).andExpect(status().isUnauthorized());
        mvc.perform(post(path).header("Idempotency-Key", "cancel-123").header("Authorization", merchantToken(merchant)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(path).header("Authorization", bearer(customer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(100003));
        long other = MERCHANTS.incrementAndGet();
        mvc.perform(request(path(other, pay.getId()), customer)).andExpect(jsonPath("$.code").value(163001));
        mvc.perform(request(path(merchant, shop.getId()), customer)).andExpect(jsonPath("$.code").value(163001));
        mvc.perform(request(path, customer + 1).param("operatorId", String.valueOf(customer)))
                .andExpect(jsonPath("$.code").value(163001));
        runAs(other, () -> assertError(this::timeout, ORDER_NOT_FOUND));
        assertTree(CREATED, null);
        assertResources(false, "LOCKED");

        mvc.perform(request(path, customer).param("operatorType", "SYSTEM").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cancelReason":"TIMEOUT","operatorType":"SYSTEM","operatorId":null,"merchantId":42}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mvc.perform(request(path, customer)).andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(post(path).header("Authorization", bearer(customer)).header("Idempotency-Key", "another-key"))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(request(path, customer + 2)).andExpect(jsonPath("$.code").value(163001));
        runAs(merchant, this::timeout);
        assertTree(CANCELED, "BUYER_CANCEL");
        assertResources(true, "UNUSED");
    }

    @Test
    void exposesAnIdempotentOperationWithoutClientControlledOperatorFields() throws Exception {
        var response = mvc.perform(get("/v3/api-docs/mall")).andExpect(status().isOk()).andReturn().getResponse();
        var operation = json.readTree(response.getContentAsString()).get("paths")
                .get("/api/mall/v1/{shopCode}/orders/{payOrderId}/cancel").get("post");
        assertThat(operation.has("requestBody")).isFalse();
        assertThat(operation.get("parameters").toString()).contains("Idempotency-Key", "payOrderId")
                .doesNotContain("operatorType", "operatorId", "cancelReason");
    }

    @Test
    void oneMillisecondEarlyKeepsAllReservations() {
        prepare(now().plusNanos(1_000_000), false);
        runAs(merchant, () -> assertError(this::timeout, ORDER_NOT_EXPIRED));
        assertTree(CREATED, null);
        assertResources(false, "LOCKED");
    }

    @Test
    void exactDeadlineIsEligibleAndFirstReasonSurvivesReplays() {
        prepare(now(), false);
        runAs(merchant, () -> {
            timeout();
            timeout();
            buyer();
        });
        assertTree(CANCELED, "TIMEOUT");
        assertResources(true, "UNUSED");
    }

    @Test
    void expressShopsReturnSameSkuToSeparateLocationsWithoutCouponOrPoints() {
        ensureMerchant(merchant);
        var shops = new ArrayList<Order>();
        runAs(merchant, () -> {
            transactions.executeWithoutResult(status -> {
                pay = expressRow(PAY, 3, null);
                assertThat(orders.insertPayOrder(pay)).isOne();
                long snapshot = insertSnapshot();
                for (int quantity : List.of(1, 2)) {
                    long location = warehouse + quantity;
                    shop = expressRow(SHOP, quantity, location);
                    shop.setPromotionDetail("{\"memberCouponId\":null,\"couponAmount\":0,\"fullReductionAmount\":0}");
                    assertThat(orders.insertShopOrder(shop)).isOne();
                    shops.add(shop);
                    Order item = expressRow(ITEM, quantity, location);
                    insertItem(item, snapshot);
                    seedStock(location);
                    stock.deduct(location, List.of(new StockLine(sku, quantity)), shop.getOrderNo());
                }
            });
            buyer();
            buyer();
            assertRow(pay, orders.selectPayOrderById(pay.getId()), logs.selectPayLogs(pay.getId()),
                    CANCELED, "BUYER_CANCEL");
            for (Order original : shops) {
                long location = original.getLocationId();
                assertRow(original, orders.selectShopOrderById(original.getId(), location),
                        logs.selectShopLogs(original.getId(), location), CANCELED, "BUYER_CANCEL");
                assertThat(stock.available(location, List.of(sku))).containsEntry(sku, 10);
                assertThat(jdbc.sql("""
                        SELECT change_qty FROM inv_stock_ledger WHERE merchant_id = ? AND biz_type = 'ORDER_CANCEL_RETURN'
                            AND biz_no = ? AND location_id = ? AND sku_id = ?
                        """).params(merchant, original.getOrderNo(), location, sku).query(Integer.class).list())
                        .containsExactly(original.getQuantity());
            }
            for (Order item : items) {
                assertRow(item, orders.selectItemOrderById(item.getId(), item.getLocationId()),
                        logs.selectItemLogs(item.getId(), item.getLocationId()), CANCELED, "BUYER_CANCEL");
            }
        });
    }

    private Order expressRow(OrderLevel level, int quantity, Long location) {
        Order order = row(level, quantity, false);
        order.setLocationId(location);
        order.setFulfillmentType(level == PAY ? null : "EXPRESS");
        order.setPromotionAmount(0L);
        order.setPointsAmount(0L);
        order.setPointsUsed(0);
        order.setPayAmount(order.getGoodsAmount());
        order.setExpiredAt(level == ITEM ? null : now().plusMinutes(15));
        return order;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void concurrentBuyersAndTimeoutsReleaseExactlyOnce(boolean includeTimeout) throws Exception {
        prepare(now().minusMinutes(1), false);
        int count = 8;
        var pool = Executors.newFixedThreadPool(count);
        var barrier = new CyclicBarrier(count);
        List<Future<?>> requests = new ArrayList<>();
        try {
            for (int index = 0; index < count; index++) {
                Runnable action = includeTimeout && index % 2 == 0 ? this::timeout : this::buyer;
                requests.add(pool.submit(() -> {
                    barrier.await(5, SECONDS);
                    runAs(merchant, action);
                    return null;
                }));
            }
            for (Future<?> request : requests) {
                request.get(15, SECONDS);
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, SECONDS)).isTrue();
        }
        String reason = MerchantContext.callAs(merchant, () -> orders.selectPayOrderById(pay.getId()).getCancelReason());
        assertThat(reason).isIn("BUYER_CANCEL", "TIMEOUT");
        assertTree(CANCELED, includeTimeout ? reason : "BUYER_CANCEL");
        assertResources(true, "UNUSED");
    }

    @Test
    void paymentHoldingThePayLockWinsAndCancellationSeesCommittedStatus() throws Exception {
        prepare(now(), false);
        var pool = Executors.newSingleThreadExecutor();
        var started = new CountDownLatch(1);
        try {
            Future<?> attempt = MerchantContext.callAs(merchant, () -> transactions.execute(status -> {
                Order locked = orders.selectPayOrderByIdForUpdate(pay.getId());
                Future<?> pending = pool.submit(() -> runAs(merchant, () -> {
                    started.countDown();
                    assertError(this::buyer, ORDER_CANCEL_NOT_ALLOWED);
                }));
                assertThatCodeWaits(started, pending);
                for (Order item : orders.selectItemsByShopId(shop.getId(), warehouse)) {
                    assertThat(orders.updateItemStatus(paid(item), CREATED)).isOne();
                }
                assertThat(orders.updateShopStatus(paid(orders.selectShopOrderById(shop.getId(), warehouse)), CREATED))
                        .isOne();
                assertThat(orders.updatePayStatus(paid(locked), CREATED)).isOne();
                coupons.use(coupon, shop.getId());
                return pending;
            }));
            attempt.get(10, SECONDS);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, SECONDS)).isTrue();
        }
        runAs(merchant, () -> assertError(this::timeout, ORDER_CANCEL_NOT_ALLOWED));
        assertTree(PAID, null);
        assertResources(false, "USED");
    }

    @Test
    void zeroAmountAlreadyPaidCannotBeCanceled() {
        prepare(now(), true);
        runAs(merchant, () -> {
            assertError(this::buyer, ORDER_CANCEL_NOT_ALLOWED);
            assertError(this::timeout, ORDER_CANCEL_NOT_ALLOWED);
        });
        assertTree(PAID, null);
        assertResources(false, "USED");
    }

    @Test
    void lastStepPointsConflictRollsBackOrderLogsStockSlotAndCoupon() {
        prepare(now(), false);
        long otherMember = member + 20;
        seedMember(otherMember, customer + 20);
        runAs(merchant, () -> {
            points.returnUsed(otherMember, 1, shop.getOrderNo());
            assertError(this::buyer, MemberErrorCode.POINTS_BIZ_NO_CONFLICT);
        });
        assertTree(CREATED, null);
        assertResources(false, "LOCKED");
    }

    @Test
    void callerRollbackUndoesEvenCompletedReleases() {
        prepare(now(), false);
        runAs(merchant, () -> transactions.executeWithoutResult(status -> {
            buyer();
            assertTree(CANCELED, "BUYER_CANCEL");
            assertResources(true, "UNUSED");
            status.setRollbackOnly();
        }));
        assertTree(CREATED, null);
        assertResources(false, "LOCKED");
    }

    @Test
    void staleItemVersionRollsBackEarlierItemUpdateAndLog() throws Exception {
        prepare(now(), false);
        var reader = new TransactionTemplate(transactions.getTransactionManager());
        reader.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var pool = Executors.newSingleThreadExecutor();
        try {
            runAs(merchant, () -> assertError(() -> reader.executeWithoutResult(status -> {
                Order second = orders.selectItemOrderById(items.getLast().getId(), warehouse);
                var changed = pool.submit(() -> runAs(merchant,
                        () -> assertThat(orders.updateItemStatus(second, CREATED)).isOne()));
                try {
                    changed.get(5, SECONDS);
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
                buyer();
            }), ORDER_STATUS_CONFLICT));
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, SECONDS)).isTrue();
        }
        items.getLast().setVersion(1);
        assertTree(CREATED, null);
        assertResources(false, "LOCKED");
    }

    private void assertThatCodeWaits(CountDownLatch started, Future<?> pending) {
        try {
            assertThat(started.await(5, SECONDS)).isTrue();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        }
        assertThatThrownBy(() -> pending.get(200, java.util.concurrent.TimeUnit.MILLISECONDS))
                .isInstanceOf(TimeoutException.class);
    }

    private Order paid(Order order) {
        order.setStatus(PAID);
        order.setPayTime(now());
        order.setUpdatedAt(now());
        order.setExpiredAt(null);
        return order;
    }

    private void buyer() {
        lifecycle.cancelUnpaid(pay.getId(), "BUYER_CANCEL", "CUSTOMER", customer);
    }

    private void timeout() {
        lifecycle.cancelUnpaid(pay.getId(), "TIMEOUT", "SYSTEM", null);
    }

    private String path(long tenant, long orderId) {
        return "/api/mall/v1/" + shopCode(tenant) + "/orders/" + orderId + "/cancel";
    }

    private String bearer(long id) {
        return "Bearer " + tokens.issue(LoginUser.customer(id));
    }

    private MockHttpServletRequestBuilder request(String path, long id) {
        return post(path).header("Authorization", bearer(id)).header("Idempotency-Key", "cancel-123");
    }

    private void assertError(Runnable operation, ErrorCode expected) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(BizException.class,
                error -> assertThat(error.errorCode()).isEqualTo(expected));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private void prepare(LocalDateTime expiry, boolean zeroPaid) {
        ensureMerchant(merchant);
        seedMember(member, customer);
        seedStock(warehouse);
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled,
                    status, created_at, updated_at)
                VALUES (?, ?, 'STORE', 0, '自提店', 'P1', 1, 'ACTIVE', NOW(3), NOW(3))
                """).params(store, merchant).update();
        jdbc.sql("""
                INSERT INTO store_pickup_slot_rule (id, merchant_id, location_id, weekdays, start_time, end_time,
                    slot_minutes, capacity_per_slot, created_at, updated_at)
                VALUES (?, ?, ?, '1,2,3,4,5,6,7', '10:00', '12:00', 60, 2, NOW(3), NOW(3))
                """).params(store, merchant, store).update();
        jdbc.sql("""
                INSERT INTO mkt_member_coupon (id, merchant_id, template_id, customer_id, member_id, status,
                    valid_start, valid_end, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'UNUSED', '2026-01-01', '2027-01-01', NOW(3), NOW(3))
                """).params(coupon, merchant, coupon + 1, customer, member).update();
        runAs(merchant, () -> transactions.executeWithoutResult(status -> {
            pay = row(PAY, 3, zeroPaid);
            pay.setExpiredAt(zeroPaid ? null : expiry);
            assertThat(orders.insertPayOrder(pay)).isOne();
            shop = row(SHOP, 3, zeroPaid);
            shop.setExpiredAt(pay.getExpiredAt());
            shop.setPickupLocationId(store);
            shop.setPickupDate(now().toLocalDate().plusDays(1));
            shop.setPickupSlotStart(LocalTime.of(10, 0));
            shop.setPickupSlotEnd(LocalTime.of(11, 0));
            shop.setPromotionDetail("""
                    {"memberCouponId":"%d","couponAmount":%d,"fullReductionAmount":30,
                     "fullReductions":[{"activityId":"33","discountAmount":30}]}
                    """.formatted(coupon, shop.getPromotionAmount() - 30));
            assertThat(orders.insertShopOrder(shop)).isOne();
            long snapshot = insertSnapshot();
            for (int quantity : List.of(1, 2)) {
                insertItem(row(ITEM, quantity, zeroPaid), snapshot);
            }
            stock.deduct(warehouse, List.of(new StockLine(sku, 3)), shop.getOrderNo());
            slots.reserve(store, shop.getPickupDate(), shop.getPickupSlotStart(), shop.getOrderNo());
            coupons.lock(customer, coupon, shop.getId());
            points.use(member, 30, shop.getOrderNo());
            if (zeroPaid) {
                coupons.use(coupon, shop.getId());
            }
        }));
    }

    private void seedStock(long location) {
        jdbc.sql("""
                INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                VALUES (?, ?, ?, ?, 10, NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, location, sku).update();
    }

    private long insertSnapshot() {
        ItemSnapshot snapshot = ItemSnapshot.builder().md5("a".repeat(32)).title("蛋糕").imageKey("cake.png")
                .specText("").specJson("{}").optionsJson("[]").price(100L).originalPrice(100L)
                .sevenDayReturn(false).presaleLeadMinutes(0).detail("{}").build();
        assertThat(snapshots.insert(snapshot)).isOne();
        return snapshot.getId();
    }

    private void insertItem(Order item, long snapshot) {
        item.setSkuId(sku);
        item.setProductId(sku + 10);
        item.setHqSkuId(hqSku);
        item.setHqProductId(hqSku + 10);
        item.setSnapshotId(snapshot);
        assertThat(orders.insertItemOrder(item)).isOne();
        items.add(item);
    }

    private void seedMember(long memberId, long customerId) {
        jdbc.sql("""
                INSERT INTO mbr_member (id, merchant_id, customer_id, points_balance, joined_at, created_at, updated_at)
                VALUES (?, ?, ?, 100, NOW(3), NOW(3), NOW(3))
                """).params(memberId, merchant, customerId).update();
    }

    private Order row(OrderLevel level, int quantity, boolean zeroPaid) {
        Order order = new Order();
        order.setId(ids.nextId());
        order.setOrderNo(numbers.next());
        order.setCreatedAt(now().minusMinutes(15));
        order.setLevel(level);
        order.setCustomerId(customer);
        order.setMemberId(member);
        order.setQuantity(quantity);
        order.setGoodsAmount(100L * quantity);
        order.setPromotionAmount((zeroPaid ? 90L : 20L) * quantity);
        order.setPointsUsed(10 * quantity);
        order.setPointsAmount(10L * quantity);
        order.setPayAmount(zeroPaid ? 0L : 70L * quantity);
        order.setFreightAmount(0L);
        order.setStatus(zeroPaid ? PAID : CREATED);
        order.setPayTime(zeroPaid ? now() : null);
        order.setVersion(0);
        if (level != PAY) {
            order.setPayOrderId(pay.getId());
            order.setParentOrderId(level == SHOP ? pay.getId() : shop.getId());
            order.setLocationId(warehouse);
            order.setFulfillmentType("PICKUP");
        }
        return order;
    }

    private void assertTree(OrderStatus expected, String reason) {
        runAs(merchant, () -> {
            assertRow(pay, orders.selectPayOrderById(pay.getId()), logs.selectPayLogs(pay.getId()), expected, reason);
            Order actual = orders.selectShopOrderById(shop.getId(), warehouse);
            assertThat(json.readTree(actual.getPromotionDetail())).isEqualTo(json.readTree(shop.getPromotionDetail()));
            assertRow(shop, actual, logs.selectShopLogs(shop.getId(), warehouse), expected, reason);
            assertThat(orders.selectShopOrderById(shop.getId(), store)).isNull();
            for (Order item : items) {
                assertRow(item, orders.selectItemOrderById(item.getId(), warehouse),
                        logs.selectItemLogs(item.getId(), warehouse), expected, reason);
            }
        });
    }

    private void assertRow(Order original, Order actual, List<OrderOperateLog> history, OrderStatus expected,
            String reason) {
        assertThat(actual.getStatus()).isEqualTo(expected);
        assertThat(actual.getVersion()).isEqualTo(original.getVersion() + (expected == original.getStatus() ? 0 : 1));
        assertThat(actual.getPayAmount()).isEqualTo(original.getPayAmount());
        assertThat(actual.getPayTime()).isEqualTo(expected == PAID ? now() : null);
        assertThat(actual.getCancelReason()).isEqualTo(reason);
        assertThat(actual.getCancelTime()).isEqualTo(expected == CANCELED ? now() : null);
        assertThat(actual.getExpiredAt()).isEqualTo(expected == CREATED ? original.getExpiredAt() : null);
        if (expected != CANCELED) {
            assertThat(history).isEmpty();
            return;
        }
        boolean buyer = "BUYER_CANCEL".equals(reason);
        assertThat(history).singleElement().satisfies(log -> {
            assertThat(log.getOrderId()).isEqualTo(original.getId());
            assertThat(log.getLevel()).isEqualTo(original.getLevel());
            assertThat(log.getOperateType()).isEqualTo("STATUS_CHANGE");
            assertThat(log.getOperatorType()).isEqualTo(buyer ? "CUSTOMER" : "SYSTEM");
            assertThat(log.getOperatorId()).isEqualTo(buyer ? customer : null);
            assertThat(log.getRemark()).isEqualTo(reason);
            assertThat(log.getCreatedAt()).isEqualTo(now());
            assertThat(json.readTree(log.getFromContent()).get("status").asString()).isEqualTo("CREATED");
            assertThat(json.readTree(log.getToContent()).get("status").asString()).isEqualTo("CANCELED");
        });
    }

    private void assertResources(boolean released, String couponStatus) {
        runAs(merchant, () -> {
            assertThat(stock.available(warehouse, List.of(sku, hqSku)))
                    .isEqualTo(Map.of(sku, released ? 10 : 7, hqSku, 0));
            assertThat(stock.available(store, List.of(sku))).containsEntry(sku, 0);
        });
        assertThat(jdbc.sql("""
                SELECT change_qty FROM inv_stock_ledger WHERE merchant_id = ? AND biz_type = 'ORDER_CANCEL_RETURN'
                    AND biz_no = ? AND location_id = ? AND sku_id = ?
                """).params(merchant, shop.getOrderNo(), warehouse, sku).query(Integer.class).list())
                .isEqualTo(released ? List.of(3) : List.of());
        assertThat(jdbc.sql("SELECT booked FROM store_pickup_slot_booking WHERE merchant_id = ? AND location_id = ?")
                .params(merchant, store).query(Integer.class).single()).isEqualTo(released ? 0 : 1);
        assertThat(jdbc.sql("SELECT status FROM store_pickup_slot_reservation WHERE merchant_id = ? AND biz_no = ?")
                .params(merchant, shop.getOrderNo()).query(String.class).single())
                .isEqualTo(released ? "RELEASED" : "RESERVED");
        assertThat(jdbc.sql("SELECT status FROM mkt_member_coupon WHERE id = ?")
                .param(coupon).query(String.class).single()).isEqualTo(couponStatus);
        assertThat(jdbc.sql("SELECT shop_order_id FROM mkt_member_coupon WHERE id = ?")
                .param(coupon).query(Long.class).optional()).isEqualTo(released ? Optional.empty() : Optional.of(shop.getId()));
        assertThat(jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?")
                .param(member).query(Integer.class).single()).isEqualTo(released ? 100 : 70);
        assertThat(jdbc.sql("""
                SELECT change_points FROM mbr_points_ledger WHERE merchant_id = ? AND member_id = ?
                    AND biz_type = 'USE_RETURN' AND biz_no = ?
                """).params(merchant, member, shop.getOrderNo()).query(Integer.class).list())
                .isEqualTo(released ? List.of(30) : List.of());
    }
}
