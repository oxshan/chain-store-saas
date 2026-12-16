package com.chainstore.app.order;

import static com.chainstore.common.tenant.MerchantContext.runAs;
import static com.chainstore.order.api.OrderErrorCode.ORDER_ALREADY_CANCELED;
import static com.chainstore.order.api.OrderErrorCode.ORDER_CANCEL_NOT_ALLOWED;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_PAYABLE;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.api.dto.OrderStatus.CANCELED;
import static com.chainstore.order.api.dto.OrderStatus.CREATED;
import static com.chainstore.order.api.dto.OrderStatus.PAID;
import static com.chainstore.order.enums.OrderLevel.ITEM;
import static com.chainstore.order.enums.OrderLevel.PAY;
import static com.chainstore.order.enums.OrderLevel.SHOP;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.ErrorCode;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.marketing.api.MarketingErrorCode;
import com.chainstore.marketing.api.MemberCouponApi;
import com.chainstore.order.api.OrderLifecycleApi;
import com.chainstore.order.api.OrderPayApi;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.api.dto.PayOrderStatusDTO;
import com.chainstore.order.api.dto.PayOrderSummaryDTO;
import com.chainstore.order.api.event.OrderPaidEvent;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Timeout(40)
class OrderPayIntegrationTest extends IntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-12-16T05:00:00.123Z"), ZoneId.of("Asia/Shanghai"));
        }
    }

    private static final AtomicLong MERCHANTS = new AtomicLong(11770000L);
    private static final String PAY_NO = "20261216125800000001";
    private static final LocalDateTime PAID_AT = LocalDateTime.parse("2026-12-16T12:58:01.456");
    private final long merchant = MERCHANTS.incrementAndGet();
    private final long customer = merchant * 100;
    private final long member = customer + 1;
    private final long coupon = customer + 2;
    private final long sku = customer + 3;

    @Autowired OrderPayApi payment;
    @Autowired OrderLifecycleApi lifecycle;
    @Autowired OrderMapper orders;
    @Autowired OrderOperateLogMapper logs;
    @Autowired ItemSnapshotMapper snapshots;
    @Autowired MemberCouponApi coupons;
    @Autowired StockApi stock;
    @Autowired MqOutbox outbox;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired JsonMapper json;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate transactions;

    private Order pay;
    private final List<Order> shops = new ArrayList<>();
    private final List<Order> items = new ArrayList<>();

    @AfterEach
    void removeOwnMessage() {
        if (pay != null) {
            jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id = ? AND topic = 'order-paid' AND msg_key = ?")
                    .params(merchant, messageKey()).update();
        }
    }

    @Test
    void summaryUsesStoredPriceAndChecksCustomerBeforeExposingState() {
        prepare(now().plusNanos(1_000_000));
        runAs(merchant, () -> {
            try {
                login(customer);
                assertThat(payment.getPayOrderForPayment(pay.getId())).isEqualTo(new PayOrderSummaryDTO(
                        pay.getId(), pay.getOrderNo(), merchant, customer, 195L, pay.getExpiredAt(), CREATED));
                login(customer + 1);
                assertError(() -> payment.getPayOrderForPayment(pay.getId()), ORDER_NOT_FOUND);
            } finally {
                SecurityContextHolder.clearContext();
            }
        });
        assertState(CREATED);
    }

    @Test
    void missingContextOtherMerchantWrongLevelAndMissingIdsCannotReadOrWrite() {
        prepare(now().plusMinutes(5));
        assertThatThrownBy(() -> payment.getPayOrderForPayment(pay.getId()))
                .isInstanceOf(MissingMerchantContextException.class);
        assertThatThrownBy(() -> payment.getPayOrderStatus(pay.getId()))
                .isInstanceOf(MissingMerchantContextException.class);
        assertThatThrownBy(() -> confirm(pay.getId())).isInstanceOf(MissingMerchantContextException.class);
        runAs(merchant + 10000, () -> assertInvisible(pay.getId()));
        runAs(merchant, () -> {
            assertInvisible(shops.getFirst().getId());
            assertInvisible(items.getFirst().getId());
            assertInvisible(ids.nextId());
        });
        assertState(CREATED);
    }

    @Test
    void payOrderStatusCoversCreatedPaidCanceledAndFulfillmentSummaryWithIsolation() {
        long pickupStoreId = ids.nextId();
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code,
                    pickup_enabled, status, created_at, updated_at, deleted)
                VALUES (?, ?, 'STORE', 0, '静安自提店', ?, 1, 'ACTIVE', NOW(3), NOW(3), 0)
                """).params(pickupStoreId, merchant, "ST" + (pickupStoreId % 1000000)).update();

        LocalDateTime expiry = now().plusMinutes(10);
        LocalDate pickupDate = LocalDate.of(2026, 12, 18);
        LocalTime slotStart = LocalTime.of(14, 0);
        LocalTime slotEnd = LocalTime.of(15, 0);
        LocalDate shipDate = LocalDate.of(2026, 12, 19);

        runAs(merchant, () -> transactions.executeWithoutResult(status -> {
            insertTree(expiry, false, null);
            Order firstShop = shops.getFirst();
            jdbc.sql("""
                    UPDATE ord_order
                    SET fulfillment_type = 'PICKUP', pickup_location_id = ?, pickup_date = ?,
                        pickup_slot_start = ?, pickup_slot_end = ?, expected_ship_date = ?
                    WHERE id = ? AND merchant_id = ?
                    """).params(pickupStoreId, pickupDate, slotStart, slotEnd, shipDate, firstShop.getId(), merchant).update();
        }));

        try {
            runAs(merchant, () -> {
                try {
                    login(customer);
                    PayOrderStatusDTO created = payment.getPayOrderStatus(pay.getId());
                    assertThat(created).isEqualTo(PayOrderStatusDTO.builder()
                            .payOrderId(pay.getId())
                            .payOrderNo(pay.getOrderNo())
                            .shopOrderId(shops.getFirst().getId())
                            .shopOrderNo(shops.getFirst().getOrderNo())
                            .merchantId(merchant)
                            .customerId(customer)
                            .payAmount(195L)
                            .status(CREATED)
                            .expiredAt(expiry)
                            .paidAt(null)
                            .fulfillmentType("PICKUP")
                            .pickupLocationName("静安自提店")
                            .pickupDate(pickupDate)
                            .pickupSlotStart(slotStart)
                            .pickupSlotEnd(slotEnd)
                            .expectedShipDate(shipDate)
                            .build());

                    login(customer + 1);
                    assertError(() -> payment.getPayOrderStatus(pay.getId()), ORDER_NOT_FOUND);
                } finally {
                    SecurityContextHolder.clearContext();
                }

                confirm(pay.getId());
                PayOrderStatusDTO paid = payment.getPayOrderStatus(pay.getId());
                assertThat(paid.getStatus()).isEqualTo(PAID);
                assertThat(paid.getPaidAt()).isEqualTo(PAID_AT);
                assertThat(paid.getExpiredAt()).isNull();
                assertThat(paid.getPickupLocationName()).isEqualTo("静安自提店");
            });

            runAs(merchant + 10000, () -> assertError(() -> payment.getPayOrderStatus(pay.getId()), ORDER_NOT_FOUND));

            // 验证 CANCELED 状态可读
            Order canceledPay = row(PAY, 100, 0, 0);
            canceledPay.setStatus(CANCELED);
            canceledPay.setCancelTime(now());
            Order canceledShop = row(SHOP, 100, 0, 0);
            canceledShop.setPayOrderId(canceledPay.getId());
            canceledShop.setParentOrderId(canceledPay.getId());
            canceledShop.setLocationId(customer + 99);
            canceledShop.setStatus(CANCELED);
            canceledShop.setExpectedShipDate(shipDate);
            runAs(merchant, () -> {
                assertThat(orders.insertPayOrder(canceledPay)).isOne();
                assertThat(orders.insertShopOrder(canceledShop)).isOne();
                PayOrderStatusDTO canceled = payment.getPayOrderStatus(canceledPay.getId());
                assertThat(canceled.getStatus()).isEqualTo(CANCELED);
                assertThat(canceled.getShopOrderId()).isEqualTo(canceledShop.getId());
                assertThat(canceled.getShopOrderNo()).isEqualTo(canceledShop.getOrderNo());
                assertThat(canceled.getFulfillmentType()).isEqualTo("EXPRESS");
                assertThat(canceled.getPickupLocationName()).isNull();
                assertThat(canceled.getExpectedShipDate()).isEqualTo(shipDate);
            });
        } finally {
            jdbc.sql("DELETE FROM store_location WHERE id = ?").param(pickupStoreId).update();
        }
    }

    @Test
    void callbackRequiresAnExistingTransaction() {
        prepare(now());
        runAs(merchant, () -> assertThatThrownBy(() -> payment.markPaid(pay.getId(), PAID_AT, PAY_NO))
                .isInstanceOf(IllegalTransactionStateException.class));
        assertState(CREATED);
    }

    @Test
    void deadlineRejectsNewPaymentButLateConfirmationAndRetriesPreserveFirstSuccess() {
        prepare(now().minusMinutes(1));
        runAs(merchant, () -> {
            assertError(() -> payment.getPayOrderForPayment(pay.getId()), ORDER_NOT_PAYABLE);
            confirm(pay.getId());
            assertError(() -> payment.getPayOrderForPayment(pay.getId()), ORDER_STATUS_CONFLICT);
            transactions.executeWithoutResult(status -> payment.markPaid(pay.getId(), now(), "another-attempt"));
            try {
                login(customer + 1);
                assertError(() -> payment.getPayOrderForPayment(pay.getId()), ORDER_NOT_FOUND);
            } finally {
                SecurityContextHolder.clearContext();
            }
        });
        assertState(PAID);
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, 100L})
    void nonPositiveAmountOrDeadlineEqualityCannotStartPayment(long amount) {
        runAs(merchant, () -> {
            pay = row(PAY, amount, 0, 0);
            pay.setExpiredAt(amount > 0 ? now() : now().plusMinutes(1));
            assertThat(orders.insertPayOrder(pay)).isOne();
            assertError(() -> payment.getPayOrderForPayment(pay.getId()), ORDER_NOT_PAYABLE);
        });
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"SHIPPED", "RECEIVED", "COMPLETED", "CLOSED"})
    void otherStatesNeverSignalCanceledPaymentCompensation(OrderStatus state) {
        runAs(merchant, () -> {
            pay = row(PAY, 100, 0, 0);
            pay.setStatus(state);
            assertThat(orders.insertPayOrder(pay)).isOne();
            assertError(() -> payment.getPayOrderForPayment(pay.getId()), ORDER_STATUS_CONFLICT);
            assertError(() -> confirm(pay.getId()), ORDER_STATUS_CONFLICT);
            assertThat(orders.selectPayOrderById(pay.getId()).getStatus()).isEqualTo(state);
            assertThat(logs.selectPayLogs(pay.getId())).isEmpty();
        });
        assertThat(messages()).isEmpty();
    }

    @Test
    void zeroAmountReusesTransitionInCreationTransactionWithoutChannelReference() {
        runAs(merchant, () -> transactions.executeWithoutResult(status -> {
            insertTree(null, true, null);
            assertError(() -> payment.getPayOrderForPayment(pay.getId()), ORDER_NOT_PAYABLE);
            payment.markPaid(pay.getId(), now(), null);
            payment.markPaid(pay.getId(), now().plusSeconds(1), null);
        }));
        assertState(PAID);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox WHERE msg_key = ?")
                .param("order-unpaid-timeout:" + pay.getOrderNo()).query(Long.class).single()).isZero();
    }

    @Test
    void rollbackAfterRegistrationUndoesOrderLogsCouponAndMessage() {
        prepare(now());
        runAs(merchant, () -> transactions.executeWithoutResult(status -> {
            payment.markPaid(pay.getId(), PAID_AT, PAY_NO);
            assertState(PAID);
            status.setRollbackOnly();
        }));
        assertState(CREATED);
    }

    @Test
    void secondShopCannotUseFirstShopsCouponAndRollsBackEarlierUse() {
        runAs(merchant, () -> {
            transactions.executeWithoutResult(status -> insertTree(now(), false, "{\"memberCouponId\":" + coupon + "}"));
            assertError(() -> confirm(pay.getId()), MarketingErrorCode.COUPON_STATUS_CONFLICT);
        });
        assertState(CREATED);
    }

    @Test
    void invalidSecondPromotionDetailRollsBackEarlierWrites() {
        runAs(merchant, () -> {
            transactions.executeWithoutResult(status -> insertTree(now(), false, "{\"couponAmount\":10}"));
            assertError(() -> confirm(pay.getId()), ORDER_STATUS_CONFLICT);
        });
        assertState(CREATED);
    }

    @Test
    void conflictingEventForCreatedOrderRollsBackWithoutReplacingExistingMessage() {
        prepare(now());
        runAs(merchant, () -> {
            transactions.executeWithoutResult(status -> assertThat(outbox.publish("order-paid", null, messageKey(),
                    new OrderPaidEvent(merchant, pay.getId(), pay.getOrderNo(), now()))).isTrue());
            List<String> original = messages();
            assertError(() -> confirm(pay.getId()), ORDER_STATUS_CONFLICT);
            assertThat(messages()).isEqualTo(original).hasSize(1);
            assertOrders(CREATED);
            assertCoupon("LOCKED");
        });
    }

    @Test
    void staleSecondItemRollsBackFirstItemAndItsLog() throws Exception {
        prepare(now());
        var reader = new TransactionTemplate(transactions.getTransactionManager());
        reader.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var pool = Executors.newSingleThreadExecutor();
        Order last = items.getLast();
        try {
            runAs(merchant, () -> assertError(() -> reader.executeWithoutResult(status -> {
                Order stale = orders.selectItemOrderById(last.getId(), last.getLocationId());
                var write = pool.submit(() -> runAs(merchant,
                        () -> assertThat(orders.updateItemStatus(stale, CREATED)).isOne()));
                try {
                    write.get(5, SECONDS);
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
                payment.markPaid(pay.getId(), PAID_AT, PAY_NO);
            }), ORDER_STATUS_CONFLICT));
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, SECONDS)).isTrue();
        }
        last.setVersion(1);
        assertState(CREATED);
    }

    @Test
    void concurrentCallbacksCommitOnce() throws Exception {
        prepare(now());
        int count = 6;
        var pool = Executors.newFixedThreadPool(count);
        var barrier = new CyclicBarrier(count);
        List<Future<?>> attempts = new ArrayList<>();
        try {
            for (int index = 0; index < count; index++) {
                attempts.add(pool.submit(() -> {
                    barrier.await(5, SECONDS);
                    runAs(merchant, () -> confirm(pay.getId()));
                    return null;
                }));
            }
            for (Future<?> attempt : attempts) {
                attempt.get(15, SECONDS);
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, SECONDS)).isTrue();
        }
        assertState(PAID);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void paymentAndTimeoutSerializeOnTheSamePay(boolean paymentFirst) throws Exception {
        prepare(now());
        seedStock();
        Runnable cancel = () -> lifecycle.cancelUnpaid(pay.getId(), "TIMEOUT", "SYSTEM", null);
        Runnable callback = () -> confirm(pay.getId());
        Runnable winner = paymentFirst ? callback : cancel;
        Runnable loser = paymentFirst ? cancel : callback;
        var pool = Executors.newSingleThreadExecutor();
        var started = new CountDownLatch(1);
        try {
            Future<?> competing = MerchantContext.callAs(merchant, () -> transactions.execute(status -> {
                orders.selectPayOrderByIdForUpdate(pay.getId());
                Future<?> pending = pool.submit(() -> runAs(merchant, () -> {
                    started.countDown();
                    assertError(loser, paymentFirst ? ORDER_CANCEL_NOT_ALLOWED : ORDER_ALREADY_CANCELED);
                }));
                try {
                    assertThat(started.await(5, SECONDS)).isTrue();
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(failure);
                }
                assertThatThrownBy(() -> pending.get(200, MILLISECONDS)).isInstanceOf(TimeoutException.class);
                winner.run();
                return pending;
            }));
            competing.get(10, SECONDS);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, SECONDS)).isTrue();
        }
        assertState(paymentFirst ? PAID : CANCELED);
        runAs(merchant, () -> {
            assertError(() -> payment.getPayOrderForPayment(pay.getId()), ORDER_STATUS_CONFLICT);
            for (Order shop : shops) {
                assertThat(stock.available(shop.getLocationId(), List.of(sku))).containsEntry(sku, paymentFirst ? 9 : 10);
            }
        });
    }

    private void prepare(LocalDateTime expiry) {
        runAs(merchant, () -> transactions.executeWithoutResult(status -> insertTree(expiry, false, null)));
    }

    private void insertTree(LocalDateTime expiry, boolean zero, String secondDetail) {
        long freight = zero ? 0 : 5;
        long discount = zero ? 100 : 10;
        pay = row(PAY, 200, zero ? 200 : discount, freight);
        pay.setExpiredAt(expiry);
        assertThat(orders.insertPayOrder(pay)).isOne();
        ItemSnapshot snapshot = ItemSnapshot.builder().md5("b".repeat(32)).title("面包").imageKey("bread.png")
                .specText("").specJson("{}").optionsJson("[]").price(100L).originalPrice(100L)
                .sevenDayReturn(false).presaleLeadMinutes(0).detail("{}").build();
        assertThat(snapshots.insert(snapshot)).isOne();
        for (int index = 0; index < 2; index++) {
            boolean first = index == 0;
            long promotion = first || zero ? discount : 0;
            Order shop = row(SHOP, 100, promotion, first ? freight : 0);
            shop.setExpiredAt(expiry);
            shop.setLocationId(customer + 4 + index);
            shop.setParentOrderId(pay.getId());
            shop.setPromotionDetail(first
                    ? "{\"memberCouponId\":\"%d\",\"couponAmount\":%d}".formatted(coupon, discount)
                    : zero ? "{\"fullReductionAmount\":100,\"couponAmount\":0}" : secondDetail);
            assertThat(orders.insertShopOrder(shop)).isOne();
            shops.add(shop);
            Order item = row(ITEM, 100, promotion, 0);
            item.setLocationId(shop.getLocationId());
            item.setParentOrderId(shop.getId());
            item.setSnapshotId(snapshot.getId());
            item.setSkuId(sku);
            item.setHqSkuId(sku);
            item.setProductId(sku + 10);
            item.setHqProductId(sku + 10);
            assertThat(orders.insertItemOrder(item)).isOne();
            items.add(item);
        }
        jdbc.sql("""
                INSERT INTO mkt_member_coupon (id, merchant_id, template_id, customer_id, member_id, status,
                    valid_start, valid_end, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'UNUSED', ?, ?, NOW(3), NOW(3))
                """).params(coupon, merchant, coupon + 10, customer, member, now().minusDays(1), now().plusDays(1)).update();
        coupons.lock(customer, coupon, shops.getFirst().getId());
    }

    private Order row(OrderLevel level, long goods, long promotion, long freight) {
        Order order = new Order();
        order.setId(ids.nextId());
        order.setOrderNo(numbers.next());
        order.setCreatedAt(now().minusMinutes(15));
        order.setLevel(level);
        order.setCustomerId(customer);
        order.setMemberId(member);
        order.setQuantity(level == PAY ? 2 : 1);
        order.setGoodsAmount(goods);
        order.setPromotionAmount(promotion);
        order.setPointsUsed(0);
        order.setPointsAmount(0L);
        order.setFreightAmount(freight);
        order.setPayAmount(goods - promotion + freight);
        order.setStatus(CREATED);
        order.setVersion(0);
        if (level != PAY) {
            order.setPayOrderId(pay.getId());
            order.setFulfillmentType("EXPRESS");
        }
        return order;
    }

    private void seedStock() {
        runAs(merchant, () -> transactions.executeWithoutResult(status -> {
            for (Order shop : shops) {
                jdbc.sql("""
                        INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                        VALUES (?, ?, ?, ?, 10, NOW(3), NOW(3))
                        """).params(ids.nextId(), merchant, shop.getLocationId(), sku).update();
                stock.deduct(shop.getLocationId(), List.of(new StockLine(sku, 1)), shop.getOrderNo());
            }
        }));
    }

    private void assertState(OrderStatus expected) {
        runAs(merchant, () -> assertOrders(expected));
        assertCoupon(switch (expected) {
            case PAID -> "USED";
            case CANCELED -> "UNUSED";
            default -> "LOCKED";
        });
        if (expected == PAID) {
            assertThat(messages()).singleElement().satisfies(payload -> assertThat(json.readTree(payload))
                    .isEqualTo(json.valueToTree(Map.of("merchantId", Long.toString(merchant),
                            "payOrderId", pay.getId().toString(), "payOrderNo", pay.getOrderNo(),
                            "paidAt", pay.getPayAmount() == 0 ? "2026-12-16T13:00:00+08:00" : "2026-12-16T12:58:01+08:00"))));
        } else {
            assertThat(messages()).isEmpty();
        }
    }

    private void assertOrders(OrderStatus expected) {
        List<Long> logIds = new ArrayList<>();
        for (Order item : items) {
            long location = item.getLocationId();
            assertRow(item, orders.selectItemOrderById(item.getId(), location),
                    logs.selectItemLogs(item.getId(), location), expected, logIds);
        }
        for (Order shop : shops) {
            long location = shop.getLocationId();
            assertRow(shop, orders.selectShopOrderById(shop.getId(), location),
                    logs.selectShopLogs(shop.getId(), location), expected, logIds);
            assertThat(orders.selectShopOrderById(shop.getId(), location + 10)).isNull();
            assertThat(logs.selectShopLogs(shop.getId(), location + 10)).isEmpty();
        }
        assertRow(pay, orders.selectPayOrderById(pay.getId()), logs.selectPayLogs(pay.getId()), expected, logIds);
        assertThat(logIds).isSorted().doesNotHaveDuplicates();
    }

    private void assertRow(Order original, Order actual, List<OrderOperateLog> history, OrderStatus expected,
            List<Long> logIds) {
        assertThat(actual.getStatus()).isEqualTo(expected);
        assertThat(actual.getPayAmount()).isEqualTo(original.getPayAmount());
        assertThat(actual.getVersion()).isEqualTo(original.getVersion() + (expected == CREATED ? 0 : 1));
        assertThat(actual.getExpiredAt()).isEqualTo(expected == CREATED ? original.getExpiredAt() : null);
        boolean zero = pay.getPayAmount() == 0;
        assertThat(actual.getPayTime()).isEqualTo(expected == PAID ? (zero ? now() : PAID_AT) : null);
        assertThat(actual.getCancelTime()).isEqualTo(expected == CANCELED ? now() : null);
        if (expected == CREATED) {
            assertThat(history).isEmpty();
            return;
        }
        assertThat(history).singleElement().satisfies(log -> {
            logIds.add(log.getId());
            assertThat(log.getOrderId()).isEqualTo(original.getId());
            assertThat(log.getLevel()).isEqualTo(original.getLevel());
            assertThat(log.getOperateType()).isEqualTo("STATUS_CHANGE");
            assertThat(log.getOperatorType()).isEqualTo("SYSTEM");
            assertThat(log.getOperatorId()).isNull();
            assertThat(log.getCreatedAt()).isEqualTo(now());
            assertThat(log.getRemark()).isEqualTo(expected == CANCELED ? "TIMEOUT" : zero ? null : PAY_NO);
            assertThat(json.readTree(log.getFromContent()).get("status").asString()).isEqualTo("CREATED");
            assertThat(json.readTree(log.getToContent()).get("status").asString()).isEqualTo(expected.name());
        });
    }

    private void assertCoupon(String status) {
        var row = jdbc.sql("SELECT status, shop_order_id, used_at FROM mkt_member_coupon WHERE id = ? AND merchant_id = ?")
                .params(coupon, merchant).query().singleRow();
        assertThat(row.get("status")).isEqualTo(status);
        assertThat(row.get("shop_order_id")).isEqualTo("UNUSED".equals(status) ? null : shops.getFirst().getId());
        assertThat(row.get("used_at")).isEqualTo("USED".equals(status) ? now() : null);
    }

    private String messageKey() {
        return "order-paid:" + pay.getOrderNo();
    }

    private List<String> messages() {
        return jdbc.sql("SELECT payload FROM sys_mq_outbox WHERE merchant_id = ? AND topic = 'order-paid' AND msg_key = ?")
                .params(merchant, messageKey()).query(String.class).list();
    }

    private void login(long customerId) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(LoginUser.customer(customerId), null, List.of()));
    }

    private void confirm(long id) {
        transactions.executeWithoutResult(status -> payment.markPaid(id, PAID_AT, PAY_NO));
    }

    private void assertInvisible(long id) {
        assertError(() -> payment.getPayOrderForPayment(id), ORDER_NOT_FOUND);
        assertError(() -> payment.getPayOrderStatus(id), ORDER_NOT_FOUND);
        assertError(() -> confirm(id), ORDER_NOT_FOUND);
    }

    private void assertError(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(expected));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
