package com.chainstore.app.order;

import static com.chainstore.common.tenant.MerchantContext.callAs;
import static com.chainstore.common.tenant.MerchantContext.runAs;
import static com.chainstore.order.enums.OrderFulfillmentType.PICKUP;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.OrderCreationBO;
import com.chainstore.order.bo.OrderReservationBO;
import com.chainstore.order.convert.CartOptionConvert;
import com.chainstore.order.dto.OrderPreviewReqDTO;
import com.chainstore.order.mapper.CartItemMapper;
import com.chainstore.order.service.CartCheckoutService;
import com.chainstore.order.service.OrderCheckoutService;
import com.chainstore.order.service.OrderCreationWriterService;
import com.chainstore.order.service.OrderReservationService;
import com.chainstore.store.api.dto.PickupSlot;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(45)
class OrderCartRaceIntegrationTest extends IntegrationTest {

    private static final AtomicLong MERCHANTS = new AtomicLong(11910000);
    private final long merchant = MERCHANTS.incrementAndGet();
    private final long store = merchant * 100;
    private final long warehouse = store + 1;
    private final long customer = store + 2;
    private final long member = store + 3;
    private final long pickup = store + 4;
    private final long express = store + 5;
    private final long coupon = store + 6;

    @Autowired OrderCheckoutService checkout;
    @Autowired OrderReservationService reservations;
    @Autowired OrderCreationWriterService writer;
    @Autowired CartCheckoutService cartCheckout;
    @Autowired CartItemMapper carts;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcClient jdbc;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;

    @BeforeEach
    void prepare() {
        ensureMerchant(merchant);
        jdbc.sql("UPDATE plat_merchant SET pickup_enabled = 1, express_enabled = 1, inventory_mode = 'SHARED' WHERE id = ?")
                .param(merchant).update();
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled,
                    status, created_at, updated_at) VALUES
                (?, ?, 'STORE', 0, '自提店', 'P1', 1, 'ACTIVE', NOW(3), NOW(3)),
                (?, ?, 'WAREHOUSE', 1, '总仓', 'HQ', 0, 'ACTIVE', NOW(3), NOW(3))
                """).params(store, merchant, warehouse, merchant).update();
        jdbc.sql("""
                INSERT INTO store_pickup_slot_rule (id, merchant_id, location_id, weekdays, start_time, end_time,
                    slot_minutes, capacity_per_slot, created_at, updated_at)
                VALUES (?, ?, ?, '1,2,3,4,5,6,7', '10:00', '12:00', 60, 5, NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, store).update();
        jdbc.sql("""
                INSERT INTO mbr_member (id, merchant_id, customer_id, points_balance, joined_at, created_at, updated_at)
                VALUES (?, ?, ?, 100, NOW(3), NOW(3), NOW(3))
                """).params(member, merchant, customer).update();
        addGroup(pickup, "PICKUP_ONLY");
        addGroup(express, "EXPRESS_ONLY");
    }

    private void addGroup(long sku, String fulfillment) {
        jdbc.sql("""
                INSERT INTO prd_product (id, merchant_id, owner_type, category_id, title, image_keys, detail_html,
                    fulfillment_type, status, created_at, updated_at)
                VALUES (?, ?, 'HQ', 1, '蛋糕', '[]', '', ?, 'ON_SALE', NOW(3), NOW(3))
                """).params(sku, merchant, fulfillment).update();
        jdbc.sql("""
                INSERT INTO prd_sku (id, merchant_id, product_id, owner_type, spec_json, price, status, created_at, updated_at)
                VALUES (?, ?, ?, 'HQ', '{}', 100, 'ACTIVE', NOW(3), NOW(3))
                """).params(sku, merchant, sku).update();
        jdbc.sql("""
                INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                VALUES (?, ?, ?, ?, 10, NOW(3), NOW(3))
                """).params(sku, merchant, warehouse, sku).update();
        jdbc.sql("""
                INSERT INTO ord_cart_item (id, merchant_id, customer_id, hq_product_id, hq_sku_id, options_json,
                    options_hash, qty, selected, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, '[]', ?, 2, 1, NOW(3), NOW(3))
                """).params(sku, merchant, customer, sku, sku, CartOptionConvert.hash("[]")).update();
    }

    @Test
    void onlyOneOfTwoQuotedOrdersCanConsumeThePickupGroup() throws Exception {
        var first = order();
        var second = order();
        assertThat(first.getShopOrderNo()).isNotEqualTo(second.getShopOrderNo());
        var quoted = new CountDownLatch(2);
        Runnable awaitBothQuotes = () -> {
            quoted.countDown();
            try {
                assertThat(quoted.await(10, SECONDS)).isTrue();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        };
        var pool = Executors.newFixedThreadPool(2);
        try {
            var left = pool.submit(() -> attempt(first, null, awaitBothQuotes));
            var right = pool.submit(() -> attempt(second, null, awaitBothQuotes));
            Long firstItem = left.get(20, SECONDS);
            Long secondItem = right.get(20, SECONDS);
            assertThat(firstItem == null).isNotEqualTo(secondItem == null);
            if (firstItem != null) {
                assertCommitted(first, firstItem);
            } else {
                assertCommitted(second, secondItem);
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, SECONDS)).isTrue();
        }
        runAs(merchant, () -> assertThat(carts.selectById(pickup)).isNull());
        assertExpressGroup();
    }

    @Test
    void committedQuantityChangeSurvivesRollbackOfOrderAndAllReservations() throws Exception {
        jdbc.sql("""
                INSERT INTO mkt_coupon_template (id, merchant_id, name, type, threshold_amount, discount_amount,
                    store_scope, product_scope, valid_type, valid_days, total_qty, issued_qty, per_customer_limit,
                    status, created_at, updated_at)
                VALUES (?, ?, '抵扣券', 'AMOUNT_OFF', 0, 20, 'ALL', 'ALL', 'RELATIVE', 10, 1, 1, 1, 'ACTIVE', NOW(3), NOW(3))
                """).params(coupon, merchant).update();
        jdbc.sql("""
                INSERT INTO mkt_member_coupon (id, merchant_id, template_id, customer_id, member_id, status,
                    valid_start, valid_end, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'UNUSED', '2020-01-01', '2099-01-01', NOW(3), NOW(3))
                """).params(coupon, merchant, coupon, customer, member).update();
        var pool = Executors.newSingleThreadExecutor();
        try {
            assertThat(attempt(order(), coupon, () -> CompletableFuture.runAsync(() -> runAs(merchant,
                    () -> transactions.executeWithoutResult(status -> assertThat(carts.updateItem(
                            customer, pickup, 3, null, LocalDateTime.now(clock))).isOne())), pool)
                    .orTimeout(10, SECONDS).join())).isNull();
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, SECONDS)).isTrue();
        }
        runAs(merchant, () -> assertThat(carts.selectById(pickup).getQty()).isEqualTo(3));
        assertExpressGroup();
        assertBalances(10, 100);
        assertCoupon("UNUSED", null);
        for (String level : List.of("PAY", "SHOP", "ITEM")) {
            assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order WHERE merchant_id = ? AND level = ?")
                    .params(merchant, level).query(Integer.class).single()).as(level).isZero();
        }
        for (String table : List.of("ord_order_operate_log", "ord_item_snapshot", "inv_stock_ledger",
                "store_pickup_slot_booking", "store_pickup_slot_reservation", "mbr_points_ledger")) {
            assertThat(jdbc.sql("SELECT COUNT(*) FROM " + table + " WHERE merchant_id = ?")
                    .param(merchant).query(Integer.class).single()).as(table).isZero();
        }
    }

    private OrderCreationBO order() {
        var now = LocalDateTime.now(clock);
        return OrderCreationBO.builder().payOrderId(ids.nextId()).payOrderNo(numbers.next())
                .shopOrderId(ids.nextId()).shopOrderNo(numbers.next()).customerId(customer).memberId(member)
                .storeId(store).createdAt(now).expiredAt(now.plusMinutes(30)).fulfillmentType(PICKUP)
                .pickupDate(now.toLocalDate().plusDays(1)).pickupSlotStart(LocalTime.of(10, 0))
                .pickupSlotEnd(LocalTime.of(11, 0)).build();
    }

    private Long attempt(OrderCreationBO order, Long couponId, Runnable afterQuote) {
        var request = new OrderPreviewReqDTO();
        request.setStoreId(store);
        request.setFulfillmentType(PICKUP);
        request.setCartItemIds(List.of(pickup));
        request.setRequestedPoints(10);
        request.setMemberCouponId(couponId);
        var consuming = new AtomicBoolean();
        try {
            return callAs(merchant, () -> transactions.execute(status -> {
                var prepared = checkout.prepare(customer, request, order.getCreatedAt());
                assertThat(prepared.getItems()).singleElement().satisfies(item -> {
                    assertThat(item.getCartItemId()).isEqualTo(pickup);
                    assertThat(item.getQty()).isEqualTo(2);
                });
                afterQuote.run();
                var slot = PickupSlot.builder().date(order.getPickupDate()).start(order.getPickupSlotStart())
                        .end(order.getPickupSlotEnd()).build();
                reservations.reserve(OrderReservationBO.builder().checkout(prepared).customerId(customer)
                        .memberId(member).storeId(store).fulfillmentType(PICKUP).pickupSlot(slot)
                        .shopOrderId(order.getShopOrderId()).shopOrderNo(order.getShopOrderNo()).build());
                writer.write(order.toBuilder().checkout(prepared).build());
                long itemId = jdbc.sql("""
                        SELECT id FROM ord_order WHERE merchant_id = ? AND level = 'ITEM' AND parent_order_id = ?
                        """).params(merchant, order.getShopOrderId()).query(Long.class).single();
                if (couponId != null) {
                    assertCommitted(order, itemId);
                    assertCoupon("LOCKED", order.getShopOrderId());
                }
                consuming.set(true);
                cartCheckout.consume(customer, prepared.getItems());
                consuming.set(false);
                return itemId;
            }));
        } catch (BizException failure) {
            assertThat(consuming.get()).as("仅清车阶段允许失败").isTrue();
            assertThat(failure.errorCode()).isEqualTo(OrderErrorCode.CART_ITEM_NOT_FOUND);
            return null;
        }
    }

    private void assertCommitted(OrderCreationBO order, long itemId) {
        assertBalances(8, 90);
        for (String table : List.of("inv_stock_ledger", "store_pickup_slot_reservation", "mbr_points_ledger")) {
            assertThat(jdbc.sql("SELECT biz_no FROM " + table + " WHERE merchant_id = ?")
                    .param(merchant).query(String.class).list()).as(table).containsExactly(order.getShopOrderNo());
        }
        assertThat(jdbc.sql("SELECT booked FROM store_pickup_slot_booking WHERE merchant_id = ?")
                .param(merchant).query(Integer.class).list()).containsExactly(1);
        long payId = order.getPayOrderId();
        long shopId = order.getShopOrderId();
        assertThat(jdbc.sql("SELECT id FROM ord_order WHERE merchant_id = ? AND level = 'PAY'")
                .param(merchant).query(Long.class).list()).containsExactly(payId);
        assertThat(childOrders("SHOP")).containsExactly(List.of(shopId, payId, payId));
        assertThat(childOrders("ITEM")).containsExactly(List.of(itemId, shopId, payId));
        assertThat(jdbc.sql("SELECT order_id FROM ord_order_operate_log WHERE merchant_id = ?")
                .param(merchant).query(Long.class).list()).containsExactlyInAnyOrder(payId, shopId, itemId);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_item_snapshot WHERE merchant_id = ?")
                .param(merchant).query(Integer.class).single()).isOne();
    }

    private List<List<Long>> childOrders(String level) {
        return jdbc.sql("SELECT id, parent_order_id, pay_order_id FROM ord_order WHERE merchant_id = ? AND level = ?")
                .params(merchant, level).query((row, index) -> List.of(row.getLong("id"),
                        row.getLong("parent_order_id"), row.getLong("pay_order_id"))).list();
    }

    private void assertCoupon(String state, Long shopOrderId) {
        assertThat(jdbc.sql("SELECT status FROM mkt_member_coupon WHERE id = ?")
                .param(coupon).query(String.class).single()).isEqualTo(state);
        assertThat(jdbc.sql("SELECT shop_order_id FROM mkt_member_coupon WHERE id = ?")
                .param(coupon).query(Long.class).optional().orElse(null)).isEqualTo(shopOrderId);
    }

    private void assertBalances(int stock, int points) {
        assertThat(jdbc.sql("SELECT available FROM inv_sku_stock WHERE id = ?")
                .param(pickup).query(Integer.class).single()).isEqualTo(stock);
        assertThat(jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?")
                .param(member).query(Integer.class).single()).isEqualTo(points);
    }

    private void assertExpressGroup() {
        runAs(merchant, () -> {
            var retained = carts.selectById(express);
            assertThat(retained.getSelected()).isTrue();
            assertThat(retained.getQty()).isEqualTo(2);
        });
        assertThat(jdbc.sql("SELECT available FROM inv_sku_stock WHERE id = ?")
                .param(express).query(Integer.class).single()).isEqualTo(10);
    }
}
