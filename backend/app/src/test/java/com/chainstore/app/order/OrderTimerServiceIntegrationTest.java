package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.marketing.api.MemberCouponApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.convert.OrderTimerConvert;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.enums.TimeoutCancelOutcome;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.OrderAutoCompleteService;
import com.chainstore.order.service.OrderAutoConfirmService;
import com.chainstore.order.service.OrderPickupOverdueService;
import com.chainstore.order.service.OrderUnpaidTimeoutService;
import com.chainstore.store.api.PickupSlotApi;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * F13-1 真实 MySQL/Redis 集成测试：未支付超时取消与资源回补、发货自动确认、签收缩短倒计时、
 * 售后期到期自动完结、超期未自提幂等标记与跨商户隔离。
 */
@Tag("integration")
@Timeout(60)
class OrderTimerServiceIntegrationTest extends IntegrationTest {

    private static final AtomicLong SEQ = new AtomicLong(
            ThreadLocalRandom.current().nextLong(7_100_000L, 9_500_000L) * 1000);

    @Autowired OrderUnpaidTimeoutService unpaidTimeoutService;
    @Autowired OrderAutoConfirmService autoConfirmService;
    @Autowired OrderAutoCompleteService autoCompleteService;
    @Autowired OrderPickupOverdueService pickupOverdueService;
    @Autowired OrderMapper orderMapper;
    @Autowired OrderOperateLogMapper logMapper;
    @Autowired ItemSnapshotMapper snapshotMapper;
    @Autowired StockApi stockApi;
    @Autowired PickupSlotApi pickupSlotApi;
    @Autowired MemberCouponApi memberCouponApi;
    @Autowired PointsApi pointsApi;
    @Autowired SnowflakeIdGenerator idGenerator;
    @Autowired OrderNoGenerator orderNoGenerator;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate transactions;

    @Test
    void unpaidTimeoutCancelsOrderRestoresFourResourcesAndProtectsPaidOrder() {
        long merchantId = newMerchant();
        long otherMerchantId = newMerchant();
        long warehouseId = SEQ.incrementAndGet();
        long storeId = SEQ.incrementAndGet();
        long customerId = SEQ.incrementAndGet();
        long memberId = SEQ.incrementAndGet();
        long couponId = SEQ.incrementAndGet();
        long skuId = SEQ.incrementAndGet();
        LocalDateTime now = LocalDateTime.now(clock);

        // 1. 准备未支付订单并占用库存、自提时段、优惠券、积分四类资源
        OrderIds unpaid = seedReservedPickupOrder(
                merchantId, warehouseId, storeId, customerId, memberId, couponId, skuId,
                OrderStatus.CREATED, now.plusMinutes(10));

        // 尚未到期返回 NOT_YET_EXPIRED，不回补资源
        assertThat(unpaidTimeoutService.handleUnpaidTimeout(merchantId, unpaid.payId()))
                .isEqualTo(TimeoutCancelOutcome.NOT_YET_EXPIRED);
        assertThat(MerchantContext.callAs(merchantId, () -> stockApi.available(warehouseId, List.of(skuId))))
                .containsEntry(skuId, 7);

        // 跨商户 B 访问按不存在处理，返回 ALREADY_TERMINAL，不影响商户 A
        assertThat(unpaidTimeoutService.handleUnpaidTimeout(otherMerchantId, unpaid.payId()))
                .isEqualTo(TimeoutCancelOutcome.ALREADY_TERMINAL);

        // 将 expired_at 调整为已到期
        jdbc.sql("UPDATE ord_order SET expired_at = ? WHERE merchant_id = ? AND id IN (?, ?)")
                .params(now.minusMinutes(1), merchantId, unpaid.payId(), unpaid.shopId())
                .update();

        assertThat(unpaidTimeoutService.handleUnpaidTimeout(merchantId, unpaid.payId()))
                .isEqualTo(TimeoutCancelOutcome.CANCELED);
        // 重复调用幂等
        assertThat(unpaidTimeoutService.handleUnpaidTimeout(merchantId, unpaid.payId()))
                .isEqualTo(TimeoutCancelOutcome.CANCELED);

        // 校验三级订单状态为 CANCELED(TIMEOUT) 且四类资源全部准确回补
        MerchantContext.runAs(merchantId, () -> {
            Order pay = orderMapper.selectPayOrderById(unpaid.payId());
            Order shop = orderMapper.selectShopOrderByIdOnly(unpaid.shopId());
            Order item = orderMapper.selectItemOrderById(unpaid.itemId(), warehouseId);
            assertThat(pay.getStatus()).isEqualTo(OrderStatus.CANCELED);
            assertThat(pay.getCancelReason()).isEqualTo("TIMEOUT");
            assertThat(shop.getStatus()).isEqualTo(OrderStatus.CANCELED);
            assertThat(item.getStatus()).isEqualTo(OrderStatus.CANCELED);
            assertThat(stockApi.available(warehouseId, List.of(skuId))).containsEntry(skuId, 10);
        });
        assertThat(jdbc.sql("SELECT booked FROM store_pickup_slot_booking WHERE merchant_id = ? AND location_id = ?")
                .params(merchantId, storeId).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT status FROM mkt_member_coupon WHERE id = ?")
                .param(couponId).query(String.class).single()).isEqualTo("UNUSED");
        assertThat(jdbc.sql("SELECT shop_order_id FROM mkt_member_coupon WHERE id = ?")
                .param(couponId).query(Long.class).optional()).isEqualTo(Optional.empty());
        assertThat(jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?")
                .param(memberId).query(Integer.class).single()).isEqualTo(100);

        // 2. 已支付订单绝不被误取消，返回 ALREADY_TERMINAL
        OrderIds paid = seedSimpleOrder(
                merchantId, warehouseId, null, OrderFulfillmentType.EXPRESS, OrderStatus.PAID,
                now.minusMinutes(5), null, null, null);
        assertThat(unpaidTimeoutService.handleUnpaidTimeout(merchantId, paid.payId()))
                .isEqualTo(TimeoutCancelOutcome.ALREADY_TERMINAL);
        MerchantContext.runAs(merchantId, () -> {
            assertThat(orderMapper.selectPayOrderById(paid.payId()).getStatus()).isEqualTo(OrderStatus.PAID);
            assertThat(orderMapper.selectShopOrderByIdOnly(paid.shopId()).getStatus()).isEqualTo(OrderStatus.PAID);
        });
    }

    @Test
    void autoConfirmTimeoutAndSignedShortenWithTwoPackages() {
        long merchantId = newMerchant();
        long otherMerchantId = newMerchant();
        long locationId = SEQ.incrementAndGet();
        LocalDateTime now = LocalDateTime.now(clock);

        // 场景 A：发货满 auto_confirm_days 到期自动确认（AUTO_TIMEOUT）
        OrderIds timeoutOrder = seedSimpleOrder(
                merchantId, locationId, null, OrderFulfillmentType.EXPRESS, OrderStatus.SHIPPED,
                now.minusMinutes(1), null, null, null);

        // 跨商户 B 无法自动确认商户 A 订单
        assertThat(MerchantContext.callAs(otherMerchantId,
                () -> autoConfirmService.autoConfirmIfExpired(timeoutOrder.shopId()))).isFalse();

        assertThat(MerchantContext.callAs(merchantId,
                () -> autoConfirmService.autoConfirmIfExpired(timeoutOrder.shopId()))).isTrue();
        // 幂等重复触发返回 false
        assertThat(MerchantContext.callAs(merchantId,
                () -> autoConfirmService.autoConfirmIfExpired(timeoutOrder.shopId()))).isFalse();

        MerchantContext.runAs(merchantId, () -> {
            Order shop = orderMapper.selectShopOrderByIdOnly(timeoutOrder.shopId());
            Order pay = orderMapper.selectPayOrderById(timeoutOrder.payId());
            Order item = orderMapper.selectItemOrderById(timeoutOrder.itemId(), locationId);
            assertThat(shop.getStatus()).isEqualTo(OrderStatus.RECEIVED);
            assertThat(shop.getReceiveType()).isEqualTo(OrderTimerConvert.RECEIVE_TYPE_AUTO_TIMEOUT);
            assertThat(shop.getReceiveTime()).isNotNull();
            assertThat(shop.getExpiredAt()).isAfter(now.plusDays(6));
            assertThat(item.getStatus()).isEqualTo(OrderStatus.RECEIVED);
            assertThat(item.getReceiveType()).isEqualTo(OrderTimerConvert.RECEIVE_TYPE_AUTO_TIMEOUT);
            assertThat(pay.getStatus()).isEqualTo(OrderStatus.RECEIVED);

            List<OrderOperateLog> shopLogs = logMapper.selectShopLogs(timeoutOrder.shopId(), locationId);
            assertThat(shopLogs).hasSize(1);
            assertThat(shopLogs.getFirst().getOperatorType()).isEqualTo("SYSTEM");
            assertThat(shopLogs.getFirst().getOperatorId()).isNull();
        });

        // 场景 B：双包裹仅签收一包不缩短；两包全部签收后缩短，到期后自动确认为 EXPRESS_SIGNED
        LocalDateTime originalDeadline = now.truncatedTo(ChronoUnit.MILLIS).plusDays(7);
        OrderIds twoPkgOrder = seedSimpleOrder(
                merchantId, locationId, null, OrderFulfillmentType.EXPRESS, OrderStatus.SHIPPED,
                originalDeadline, null, null, null);
        LocalDateTime pkg1SignedAt = now.minusDays(5);
        LocalDateTime pkg2SignedAt = now.minusDays(4);
        long pkg1Id = insertShipment(merchantId, twoPkgOrder.shopId(), 1, pkg1SignedAt);
        long pkg2Id = insertShipment(merchantId, twoPkgOrder.shopId(), 2, null);

        // 仅签收一包 -> 不缩短
        assertThat(MerchantContext.callAs(merchantId,
                () -> autoConfirmService.shortenConfirmDeadlineOnAllSigned(twoPkgOrder.shopId()))).isFalse();
        MerchantContext.runAs(merchantId, () -> {
            Order shop = orderMapper.selectShopOrderByIdOnly(twoPkgOrder.shopId());
            assertThat(shop.getStatusEx()).isNull();
            assertThat(shop.getExpiredAt()).isEqualTo(originalDeadline);
        });

        // 第二包也签收（最晚签收时间在 4 天前，signed_auto_confirm_days=3 -> 新截止时间在 1 天前，已到期）
        jdbc.sql("UPDATE ful_shipment SET signed_at = ?, updated_at = NOW(3) WHERE merchant_id = ? AND id = ?")
                .params(pkg2SignedAt, merchantId, pkg2Id)
                .update();
        assertThat(pkg1Id).isPositive();

        assertThat(MerchantContext.callAs(merchantId,
                () -> autoConfirmService.shortenConfirmDeadlineOnAllSigned(twoPkgOrder.shopId()))).isTrue();
        // 再次调用幂等返回 false
        assertThat(MerchantContext.callAs(merchantId,
                () -> autoConfirmService.shortenConfirmDeadlineOnAllSigned(twoPkgOrder.shopId()))).isFalse();

        MerchantContext.runAs(merchantId, () -> {
            Order shop = orderMapper.selectShopOrderByIdOnly(twoPkgOrder.shopId());
            assertThat(shop.getStatusEx()).isEqualTo(OrderTimerConvert.STATUS_EX_SIGNED_AUTO_CONFIRM);
            assertThat(shop.getExpiredAt()).isBefore(now);
        });

        // 触发到期自动确认 -> 变为 RECEIVED(EXPRESS_SIGNED) 且清空 status_ex
        assertThat(MerchantContext.callAs(merchantId,
                () -> autoConfirmService.autoConfirmIfExpired(twoPkgOrder.shopId()))).isTrue();
        MerchantContext.runAs(merchantId, () -> {
            Order shop = orderMapper.selectShopOrderByIdOnly(twoPkgOrder.shopId());
            Order pay = orderMapper.selectPayOrderById(twoPkgOrder.payId());
            assertThat(shop.getStatus()).isEqualTo(OrderStatus.RECEIVED);
            assertThat(shop.getStatusEx()).isNull();
            assertThat(shop.getReceiveType()).isEqualTo(OrderTimerConvert.RECEIVE_TYPE_EXPRESS_SIGNED);
            assertThat(pay.getStatus()).isEqualTo(OrderStatus.RECEIVED);
        });
    }

    @ParameterizedTest
    @CsvSource({"NONE, APPLIED, REJECTED", "IN_PROGRESS, NONE, PARTIAL_REFUNDED",
            "UNKNOWN, NONE, PARTIAL_REFUNDED", "NONE, IN_PROGRESS, PARTIAL_REFUNDED",
            "NONE, UNKNOWN, PARTIAL_REFUNDED"})
    void autoCompleteRespectsActiveAfterSaleAndSyncsPayOrder(
            String shopReverse, String itemReverse, String terminalReverse) {
        long merchantId = newMerchant();
        long otherMerchantId = newMerchant();
        long locationId = SEQ.incrementAndGet();
        LocalDateTime now = LocalDateTime.now(clock);

        OrderIds order = seedSimpleOrder(
                merchantId, locationId, null, OrderFulfillmentType.EXPRESS, OrderStatus.RECEIVED,
                now.minusMinutes(1), null, null, null);

        setReverseStatus(merchantId, order.shopId(), shopReverse);
        setReverseStatus(merchantId, order.itemId(), itemReverse);
        assertThat(MerchantContext.callAs(merchantId,
                () -> autoCompleteService.autoCompleteIfExpired(order.shopId()))).isFalse();

        setReverseStatus(merchantId, order.shopId(), "PARTIAL_REFUNDED");
        setReverseStatus(merchantId, order.itemId(), terminalReverse);
        assertThat(MerchantContext.callAs(otherMerchantId,
                () -> autoCompleteService.autoCompleteIfExpired(order.shopId()))).isFalse();

        // 商户 A 正常完结，同步推进 ITEM / SHOP / PAY 至 COMPLETED
        assertThat(MerchantContext.callAs(merchantId,
                () -> autoCompleteService.autoCompleteIfExpired(order.shopId()))).isTrue();
        // 幂等
        assertThat(MerchantContext.callAs(merchantId,
                () -> autoCompleteService.autoCompleteIfExpired(order.shopId()))).isFalse();

        MerchantContext.runAs(merchantId, () -> {
            Order item = orderMapper.selectItemOrderById(order.itemId(), locationId);
            Order shop = orderMapper.selectShopOrderByIdOnly(order.shopId());
            Order pay = orderMapper.selectPayOrderById(order.payId());
            assertThat(item.getStatus()).isEqualTo(OrderStatus.COMPLETED);
            assertThat(item.getReverseStatus()).isEqualTo(terminalReverse);
            assertThat(shop.getReverseStatus()).isEqualTo("PARTIAL_REFUNDED");
            assertThat(item.getCompleteTime()).isNotNull();
            assertThat(shop.getStatus()).isEqualTo(OrderStatus.COMPLETED);
            assertThat(shop.getCompleteTime()).isNotNull();
            assertThat(shop.getExpiredAt()).isNull();
            assertThat(pay.getStatus()).isEqualTo(OrderStatus.COMPLETED);
            assertThat(pay.getCompleteTime()).isNotNull();
            assertThat(pay.getExpiredAt()).isNull();
            assertThat(logMapper.selectPayLogs(order.payId())).hasSize(1);
            assertThat(logMapper.selectShopLogs(order.shopId(), locationId)).hasSize(1);
            assertThat(logMapper.selectItemLogs(order.itemId(), locationId)).hasSize(1);
        });
    }

    @Test
    void mixedRefundKeepsClosedItemUntouchedAndCompletesRemainingItemOnce() {
        long merchantId = newMerchant();
        long locationId = SEQ.incrementAndGet();
        OrderIds order = seedSimpleOrder(merchantId, locationId, null, OrderFulfillmentType.EXPRESS,
                OrderStatus.RECEIVED, LocalDateTime.now(clock).minusMinutes(1), null, null, null);
        setReverseStatus(merchantId, order.shopId(), "PARTIAL_REFUNDED");
        MerchantContext.runAs(merchantId, () -> {
            Order closed = orderMapper.selectItemOrderById(order.itemId(), locationId);
            closed.setId(idGenerator.nextId());
            closed.setOrderNo(orderNoGenerator.next());
            closed.setSkuId(SEQ.incrementAndGet());
            closed.setStatus(OrderStatus.CLOSED);
            assertThat(orderMapper.insertItemOrder(closed)).isOne();
            setReverseStatus(merchantId, closed.getId(), "REFUNDED");

            assertThat(autoCompleteService.autoCompleteIfExpired(order.shopId())).isTrue();
            assertThat(autoCompleteService.autoCompleteIfExpired(order.shopId())).isFalse();
            Order unchanged = orderMapper.selectItemOrderById(closed.getId(), locationId);
            assertThat(unchanged.getStatus()).isEqualTo(OrderStatus.CLOSED);
            assertThat(unchanged.getReverseStatus()).isEqualTo("REFUNDED");
            assertThat(unchanged.getVersion()).isZero();
            assertThat(unchanged.getCompleteTime()).isNull();
            assertThat(logMapper.selectItemLogs(closed.getId(), locationId)).isEmpty();
            assertThat(orderMapper.selectItemOrderById(order.itemId(), locationId).getStatus())
                    .isEqualTo(OrderStatus.COMPLETED);
            assertThat(orderMapper.selectShopOrderByIdOnly(order.shopId()).getStatus()).isEqualTo(OrderStatus.COMPLETED);
            assertThat(orderMapper.selectPayOrderById(order.payId()).getStatus()).isEqualTo(OrderStatus.COMPLETED);
            assertThat(logMapper.selectItemLogs(order.itemId(), locationId)).hasSize(1);
            assertThat(logMapper.selectShopLogs(order.shopId(), locationId)).hasSize(1);
            assertThat(logMapper.selectPayLogs(order.payId())).hasSize(1);
        });
    }

    private void setReverseStatus(long merchantId, long orderId, String reverseStatus) {
        assertThat(jdbc.sql("UPDATE ord_order SET reverse_status = ? WHERE merchant_id = ? AND id = ?")
                .params(reverseStatus, merchantId, orderId).update()).isOne();
    }

    @Test
    void pickupOverdueMarksIdempotentlyAndIsolatesMerchants() {
        long merchantA = newMerchant();
        long merchantB = newMerchant();
        long storeA = SEQ.incrementAndGet();
        long storeB = SEQ.incrementAndGet();
        LocalDate yesterday = LocalDate.now(clock).minusDays(1);
        LocalDate tomorrow = LocalDate.now(clock).plusDays(1);

        OrderIds overdueA = seedSimpleOrder(
                merchantA, storeA, storeA, OrderFulfillmentType.PICKUP, OrderStatus.PAID,
                null, yesterday, LocalTime.of(10, 0), LocalTime.of(11, 0));
        OrderIds futureA = seedSimpleOrder(
                merchantA, storeA, storeA, OrderFulfillmentType.PICKUP, OrderStatus.PAID,
                null, tomorrow, LocalTime.of(10, 0), LocalTime.of(11, 0));
        OrderIds overdueB = seedSimpleOrder(
                merchantB, storeB, storeB, OrderFulfillmentType.PICKUP, OrderStatus.PAID,
                null, yesterday, LocalTime.of(10, 0), LocalTime.of(11, 0));

        // 商户 A 扫描仅标记商户 A 的超期单，不标记未来单，不影响商户 B
        int firstCount = MerchantContext.callAs(merchantA,
                () -> pickupOverdueService.markOverduePickupOrdersInCurrentMerchant(100));
        assertThat(firstCount).isEqualTo(1);

        // 重复扫描幂等，返回 0 且不重复写日志
        int secondCount = MerchantContext.callAs(merchantA,
                () -> pickupOverdueService.markOverduePickupOrdersInCurrentMerchant(100));
        assertThat(secondCount).isZero();

        MerchantContext.runAs(merchantA, () -> {
            assertThat(orderMapper.selectShopOrderByIdOnly(overdueA.shopId()).getStatusEx())
                    .isEqualTo(OrderTimerConvert.STATUS_EX_PICKUP_OVERDUE);
            assertThat(orderMapper.selectShopOrderByIdOnly(futureA.shopId()).getStatusEx()).isNull();
            assertThat(logMapper.selectShopLogs(overdueA.shopId(), storeA)).hasSize(1);
        });
        MerchantContext.runAs(merchantB, () -> {
            assertThat(orderMapper.selectShopOrderByIdOnly(overdueB.shopId()).getStatusEx()).isNull();
        });
    }

    private long newMerchant() {
        long merchantId = SEQ.incrementAndGet();
        ensureMerchant(merchantId);
        return merchantId;
    }

    private OrderIds seedReservedPickupOrder(
            long merchantId,
            long warehouseId,
            long storeId,
            long customerId,
            long memberId,
            long couponId,
            long skuId,
            OrderStatus status,
            LocalDateTime expiredAt) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate pickupDate = now.toLocalDate().plusDays(1);
        LocalTime slotStart = LocalTime.of(10, 0);
        LocalTime slotEnd = LocalTime.of(11, 0);

        jdbc.sql("""
                INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                VALUES (?, ?, ?, ?, 10, NOW(3), NOW(3))
                """).params(idGenerator.nextId(), merchantId, warehouseId, skuId).update();
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled,
                    status, created_at, updated_at)
                VALUES (?, ?, 'STORE', 0, 'F13自提店', ?, 1, 'ACTIVE', NOW(3), NOW(3))
                """).params(storeId, merchantId, "P" + storeId).update();
        jdbc.sql("""
                INSERT INTO store_pickup_slot_rule (id, merchant_id, location_id, weekdays, start_time, end_time,
                    slot_minutes, capacity_per_slot, created_at, updated_at)
                VALUES (?, ?, ?, '1,2,3,4,5,6,7', '10:00', '12:00', 60, 5, NOW(3), NOW(3))
                """).params(idGenerator.nextId(), merchantId, storeId).update();
        jdbc.sql("""
                INSERT INTO mkt_member_coupon (id, merchant_id, template_id, customer_id, member_id, status,
                    valid_start, valid_end, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'UNUSED', '2026-01-01', '2027-01-01', NOW(3), NOW(3))
                """).params(couponId, merchantId, couponId + 1, customerId, memberId).update();
        jdbc.sql("""
                INSERT INTO mbr_member (id, merchant_id, customer_id, points_balance, joined_at, created_at, updated_at)
                VALUES (?, ?, ?, 100, NOW(3), NOW(3), NOW(3))
                """).params(memberId, merchantId, customerId).update();

        return MerchantContext.callAs(merchantId, () -> transactions.execute(tx -> {
            long payId = idGenerator.nextId();
            long shopId = idGenerator.nextId();
            long itemId = idGenerator.nextId();
            String payNo = orderNoGenerator.next();
            String shopNo = orderNoGenerator.next();
            String itemNo = orderNoGenerator.next();
            long snapId = insertSnapshot(now);

            Order pay = buildBaseOrder(payId, payNo, OrderLevel.PAY, null, null, customerId, memberId,
                    null, null, null, 3, 300L, 60L, 30, 30L, 210L, status, expiredAt, null, null, null, now);
            orderMapper.insertPayOrder(pay);

            Order shop = buildBaseOrder(shopId, shopNo, OrderLevel.SHOP, payId, payId, customerId, memberId,
                    warehouseId, storeId, OrderFulfillmentType.PICKUP.name(), 3, 300L, 60L, 30, 30L, 210L,
                    status, expiredAt, pickupDate, slotStart, slotEnd, now);
            shop.setPromotionDetail("{\"memberCouponId\":\"" + couponId + "\",\"couponAmount\":60}");
            orderMapper.insertShopOrder(shop);

            Order item = buildBaseOrder(itemId, itemNo, OrderLevel.ITEM, shopId, payId, customerId, memberId,
                    warehouseId, null, OrderFulfillmentType.PICKUP.name(), 3, 300L, 60L, 30, 30L, 210L,
                    status, null, null, null, null, now);
            item.setProductId(skuId + 10);
            item.setSkuId(skuId);
            item.setHqProductId(skuId + 20);
            item.setHqSkuId(skuId + 30);
            item.setSnapshotId(snapId);
            orderMapper.insertItemOrder(item);

            stockApi.deduct(warehouseId, List.of(new StockLine(skuId, 3)), shopNo);
            pickupSlotApi.reserve(storeId, pickupDate, slotStart, shopNo);
            memberCouponApi.lock(customerId, couponId, shopId);
            pointsApi.use(memberId, 30, shopNo);
            return new OrderIds(payId, shopId, itemId);
        }));
    }

    private OrderIds seedSimpleOrder(
            long merchantId,
            long locationId,
            Long pickupLocationId,
            OrderFulfillmentType fulfillmentType,
            OrderStatus status,
            LocalDateTime expiredAt,
            LocalDate pickupDate,
            LocalTime slotStart,
            LocalTime slotEnd) {
        LocalDateTime now = LocalDateTime.now(clock);
        long customerId = SEQ.incrementAndGet();
        long memberId = SEQ.incrementAndGet();
        long skuId = SEQ.incrementAndGet();
        return MerchantContext.callAs(merchantId, () -> {
            long payId = idGenerator.nextId();
            long shopId = idGenerator.nextId();
            long itemId = idGenerator.nextId();
            long snapId = insertSnapshot(now);

            Order pay = buildBaseOrder(payId, orderNoGenerator.next(), OrderLevel.PAY, null, null, customerId, memberId,
                    null, null, null, 2, 4000L, 0L, 0, 0L, 4000L, status, expiredAt, null, null, null, now);
            orderMapper.insertPayOrder(pay);

            Order shop = buildBaseOrder(shopId, orderNoGenerator.next(), OrderLevel.SHOP, payId, payId,
                    customerId, memberId, locationId, pickupLocationId, fulfillmentType.name(),
                    2, 4000L, 0L, 0, 0L, 4000L, status, expiredAt, pickupDate, slotStart, slotEnd, now);
            orderMapper.insertShopOrder(shop);

            Order item = buildBaseOrder(itemId, orderNoGenerator.next(), OrderLevel.ITEM, shopId, payId,
                    customerId, memberId, locationId, null, fulfillmentType.name(),
                    2, 4000L, 0L, 0, 0L, 4000L, status, null, null, null, null, now);
            item.setProductId(skuId + 10);
            item.setSkuId(skuId);
            item.setSnapshotId(snapId);
            orderMapper.insertItemOrder(item);
            return new OrderIds(payId, shopId, itemId);
        });
    }

    private long insertSnapshot(LocalDateTime now) {
        ItemSnapshot snap = ItemSnapshot.builder()
                .md5(UUID.randomUUID().toString().replace("-", ""))
                .title("定时测试商品")
                .imageKey("img/timer.png")
                .specText("标准")
                .specJson("{}")
                .optionsJson("[]")
                .originalPrice(2000L)
                .price(2000L)
                .sevenDayReturn(true)
                .presaleLeadMinutes(0)
                .detail("{}")
                .build();
        snap.setId(idGenerator.nextId());
        snap.setCreatedAt(now);
        snap.setUpdatedAt(now);
        snapshotMapper.insert(snap);
        return snap.getId();
    }

    private long insertShipment(long merchantId, long shopOrderId, int packageSeq, LocalDateTime signedAt) {
        long id = idGenerator.nextId();
        jdbc.sql("""
                INSERT INTO ful_shipment (id, merchant_id, shop_order_id, shipment_type, package_seq,
                    company_code, waybill_no, shipped_by, shipped_at, signed_at, created_at, updated_at)
                VALUES (?, ?, ?, 'DELIVERY', ?, 'SF', ?, 1, NOW(3), ?, NOW(3), NOW(3))
                """).params(id, merchantId, shopOrderId, packageSeq, "SF" + id, signedAt).update();
        return id;
    }

    private static Order buildBaseOrder(
            long id,
            String orderNo,
            OrderLevel level,
            Long parentOrderId,
            Long payOrderId,
            long customerId,
            long memberId,
            Long locationId,
            Long pickupLocationId,
            String fulfillmentType,
            int quantity,
            long goodsAmount,
            long promotionAmount,
            int pointsUsed,
            long pointsAmount,
            long payAmount,
            OrderStatus status,
            LocalDateTime expiredAt,
            LocalDate pickupDate,
            LocalTime slotStart,
            LocalTime slotEnd,
            LocalDateTime now) {
        Order order = new Order();
        order.setId(id);
        order.setOrderNo(orderNo);
        order.setLevel(level);
        order.setParentOrderId(parentOrderId);
        order.setPayOrderId(payOrderId);
        order.setCustomerId(customerId);
        order.setMemberId(memberId);
        order.setLocationId(locationId);
        order.setPickupLocationId(pickupLocationId);
        order.setFulfillmentType(fulfillmentType);
        order.setQuantity(quantity);
        order.setGoodsAmount(goodsAmount);
        order.setPromotionAmount(promotionAmount);
        order.setPointsUsed(pointsUsed);
        order.setPointsAmount(pointsAmount);
        order.setFreightAmount(0L);
        order.setPayAmount(payAmount);
        order.setStatus(status);
        order.setPayTime(status == OrderStatus.CREATED ? null : now);
        order.setExpiredAt(expiredAt);
        order.setPickupDate(pickupDate);
        order.setPickupSlotStart(slotStart);
        order.setPickupSlotEnd(slotEnd);
        order.setPlatformType("H5");
        order.setSource("MALL");
        order.setCreatedAt(now);
        order.setVersion(0);
        return order;
    }

    private record OrderIds(long payId, long shopId, long itemId) {
    }
}
