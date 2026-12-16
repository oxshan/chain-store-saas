package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.event.ShipmentSignedEvent;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.api.event.OrderUnpaidTimeoutEvent;
import com.chainstore.order.convert.OrderTimerConvert;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.job.OrderTimerJob;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.mq.OrderUnpaidTimeoutConsumer;
import com.chainstore.order.mq.ShipmentSignedConsumer;
import com.chainstore.order.service.OrderShipmentSignedService;
import com.chainstore.order.service.OrderTimerScanService;
import com.chainstore.order.service.OrderUnpaidTimeoutService;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.rocketmq.client.apis.consumer.ConsumeResult;
import org.apache.rocketmq.client.apis.message.MessageId;
import org.apache.rocketmq.client.apis.message.MessageView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * F13-2 跨商户订单定时调度、MQ 消费接线与异常隔离集成测试（真实 MySQL / Redis）。
 */
@Tag("integration")
@Timeout(60)
class OrderTimerWiringIntegrationTest extends IntegrationTest {

    private static final AtomicLong SEQ = new AtomicLong(
            ThreadLocalRandom.current().nextLong(9_600_000L, 12_000_000L) * 1000);

    @Autowired OrderTimerScanService orderTimerScanService;
    @Autowired OrderUnpaidTimeoutService orderUnpaidTimeoutService;
    @Autowired OrderShipmentSignedService orderShipmentSignedService;
    @Autowired ObjectProvider<OrderTimerJob> orderTimerJobProvider;
    @Autowired OrderMapper orderMapper;
    @Autowired OrderOperateLogMapper logMapper;
    @Autowired ItemSnapshotMapper snapshotMapper;
    @Autowired SnowflakeIdGenerator idGenerator;
    @Autowired OrderNoGenerator orderNoGenerator;
    @Autowired JsonMapper jsonMapper;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;

    private final List<Long> createdMerchants = new ArrayList<>();

    @BeforeEach
    void resetCreatedMerchants() {
        createdMerchants.clear();
    }

    @AfterEach
    void cleanUpSeededData() {
        for (Long merchantId : createdMerchants) {
            jdbc.sql("DELETE FROM ful_shipment WHERE merchant_id = ?").param(merchantId).update();
            jdbc.sql("DELETE FROM ord_order_operate_log WHERE merchant_id = ?").param(merchantId).update();
            jdbc.sql("DELETE FROM ord_order WHERE merchant_id = ?").param(merchantId).update();
            jdbc.sql("DELETE FROM ord_item_snapshot WHERE merchant_id = ?").param(merchantId).update();
        }
        jdbc.sql("DELETE FROM sys_mq_outbox").update();
        createdMerchants.clear();
    }

    @Test
    void timerJobIsDisabledInTestProfile() {
        assertThat(orderTimerJobProvider.getIfAvailable()).isNull();
    }

    @Test
    void crossMerchantScanCancelsExpiredUnpaidOrdersAndConsumerHandlesOutcomes() {
        long merchantA = newMerchant();
        long merchantB = newMerchant();
        long locA = SEQ.incrementAndGet();
        long locB = SEQ.incrementAndGet();
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime longExpired = now.minusDays(30);

        OrderIds expiredA = seedSimpleOrder(
                merchantA, locA, null, OrderFulfillmentType.EXPRESS, OrderStatus.CREATED,
                longExpired, null, null, null);
        OrderIds expiredB = seedSimpleOrder(
                merchantB, locB, null, OrderFulfillmentType.EXPRESS, OrderStatus.CREATED,
                longExpired.plusSeconds(1), null, null, null);
        OrderIds notYetExpiredA = seedSimpleOrder(
                merchantA, locA, null, OrderFulfillmentType.EXPRESS, OrderStatus.CREATED,
                now.plusMinutes(20), null, null, null);
        OrderIds paidB = seedSimpleOrder(
                merchantB, locB, null, OrderFulfillmentType.EXPRESS, OrderStatus.PAID,
                longExpired, null, null, null);

        // 先测 OrderUnpaidTimeoutConsumer：未到期返回 FAILURE，不误取消
        OrderUnpaidTimeoutConsumer consumer = new OrderUnpaidTimeoutConsumer(orderUnpaidTimeoutService, jsonMapper);
        OrderUnpaidTimeoutEvent earlyEvent = new OrderUnpaidTimeoutEvent(
                merchantA, notYetExpiredA.payId(), "EARLY", now.plusMinutes(20));
        assertThat(consumer.consume(messageOf(jsonMapper.writeValueAsString(earlyEvent))))
                .isEqualTo(ConsumeResult.FAILURE);
        // 坏报文丢弃返回 SUCCESS
        assertThat(consumer.consume(messageOf("{bad-json"))).isEqualTo(ConsumeResult.SUCCESS);

        // 跨商户扫描取消 merchantA 与 merchantB 的到期未支付单
        int canceled = orderTimerScanService.scanUnpaidTimeoutOrders();
        assertThat(canceled).isGreaterThanOrEqualTo(2);

        MerchantContext.runAs(merchantA, () -> {
            Order pay = orderMapper.selectPayOrderById(expiredA.payId());
            Order shop = orderMapper.selectShopOrderByIdOnly(expiredA.shopId());
            assertThat(pay.getStatus()).isEqualTo(OrderStatus.CANCELED);
            assertThat(pay.getCancelReason()).isEqualTo("TIMEOUT");
            assertThat(shop.getStatus()).isEqualTo(OrderStatus.CANCELED);
            assertThat(orderMapper.selectPayOrderById(notYetExpiredA.payId()).getStatus())
                    .isEqualTo(OrderStatus.CREATED);
        });
        MerchantContext.runAs(merchantB, () -> {
            assertThat(orderMapper.selectPayOrderById(expiredB.payId()).getStatus())
                    .isEqualTo(OrderStatus.CANCELED);
            assertThat(orderMapper.selectPayOrderById(paidB.payId()).getStatus())
                    .isEqualTo(OrderStatus.PAID);
        });

        // 已取消与已支付订单再次经 consumer 消费均幂等返回 SUCCESS
        OrderUnpaidTimeoutEvent paidEvent = new OrderUnpaidTimeoutEvent(
                merchantB, paidB.payId(), "PAID", longExpired);
        assertThat(consumer.consume(messageOf(jsonMapper.writeValueAsString(paidEvent))))
                .isEqualTo(ConsumeResult.SUCCESS);
    }

    @Test
    void shipmentSignedConsumerShortensDeadlineOnlyWhenAllPackagesSignedThenScanAutoConfirms() {
        long merchantId = newMerchant();
        long locationId = SEQ.incrementAndGet();
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime originalDeadline = now.plusDays(7);

        OrderIds twoPkgOrder = seedSimpleOrder(
                merchantId, locationId, null, OrderFulfillmentType.EXPRESS, OrderStatus.SHIPPED,
                originalDeadline, null, null, null);
        // 将最晚签收时间放在 40 天前，缩短后 expired_at 位于 37 天前，必然落入本批扫描前列
        LocalDateTime pkg1SignedAt = now.minusDays(41);
        LocalDateTime pkg2SignedAt = now.minusDays(40);
        long pkg1Id = insertShipment(merchantId, twoPkgOrder.shopId(), 1, pkg1SignedAt);
        long pkg2Id = insertShipment(merchantId, twoPkgOrder.shopId(), 2, null);

        ShipmentSignedConsumer consumer = new ShipmentSignedConsumer(orderShipmentSignedService, jsonMapper);

        // 1. 仅签收第一包 -> 消费成功但不缩短 expired_at
        ShipmentSignedEvent firstSignedEvent = ShipmentSignedEvent.builder()
                .eventId("evt-pkg1-" + pkg1Id)
                .merchantId(merchantId)
                .shipmentId(pkg1Id)
                .shopOrderId(twoPkgOrder.shopId())
                .signedAt(pkg1SignedAt)
                .build();
        assertThat(consumer.consume(messageOf(jsonMapper.writeValueAsString(firstSignedEvent))))
                .isEqualTo(ConsumeResult.SUCCESS);
        MerchantContext.runAs(merchantId, () -> {
            Order shop = orderMapper.selectShopOrderByIdOnly(twoPkgOrder.shopId());
            assertThat(shop.getStatusEx()).isNull();
            assertThat(shop.getExpiredAt()).isEqualTo(originalDeadline);
        });

        // 2. 第二包签收 -> 经 ShipmentSignedConsumer 缩短 expired_at 并标记 SIGNED_AUTO_CONFIRM
        jdbc.sql("UPDATE ful_shipment SET signed_at = ?, updated_at = NOW(3) WHERE merchant_id = ? AND id = ?")
                .params(pkg2SignedAt, merchantId, pkg2Id)
                .update();
        ShipmentSignedEvent secondSignedEvent = ShipmentSignedEvent.builder()
                .eventId("evt-pkg2-" + pkg2Id)
                .merchantId(merchantId)
                .shipmentId(pkg2Id)
                .shopOrderId(twoPkgOrder.shopId())
                .signedAt(pkg2SignedAt)
                .build();
        assertThat(consumer.consume(messageOf(jsonMapper.writeValueAsString(secondSignedEvent))))
                .isEqualTo(ConsumeResult.SUCCESS);
        // 重复投递幂等
        assertThat(consumer.consume(messageOf(jsonMapper.writeValueAsString(secondSignedEvent))))
                .isEqualTo(ConsumeResult.SUCCESS);

        MerchantContext.runAs(merchantId, () -> {
            Order shop = orderMapper.selectShopOrderByIdOnly(twoPkgOrder.shopId());
            assertThat(shop.getStatusEx()).isEqualTo(OrderTimerConvert.STATUS_EX_SIGNED_AUTO_CONFIRM);
            assertThat(shop.getExpiredAt()).isBefore(now);
        });

        // 3. 定时兜底扫描推进为 RECEIVED(EXPRESS_SIGNED) 且清空 status_ex
        int confirmed = orderTimerScanService.scanAutoConfirmOrders();
        assertThat(confirmed).isGreaterThanOrEqualTo(1);

        MerchantContext.runAs(merchantId, () -> {
            Order shop = orderMapper.selectShopOrderByIdOnly(twoPkgOrder.shopId());
            Order pay = orderMapper.selectPayOrderById(twoPkgOrder.payId());
            assertThat(shop.getStatus()).isEqualTo(OrderStatus.RECEIVED);
            assertThat(shop.getStatusEx()).isNull();
            assertThat(shop.getReceiveType()).isEqualTo(OrderTimerConvert.RECEIVE_TYPE_EXPRESS_SIGNED);
            assertThat(pay.getStatus()).isEqualTo(OrderStatus.RECEIVED);
        });
    }

    @Test
    void crossMerchantScanAutoCompletesExpiredReceivedOrdersAndMarksPickupOverdue() {
        long merchantA = newMerchant();
        long merchantB = newMerchant();
        long locA = SEQ.incrementAndGet();
        long locB = SEQ.incrementAndGet();
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime longExpired = now.minusDays(30);
        LocalDate yesterday = LocalDate.now(clock).minusDays(1);
        LocalDate tomorrow = LocalDate.now(clock).plusDays(1);

        // 售后期到期 RECEIVED 单（merchantA 正常到期，merchantB 有进行中售后应跳过）
        OrderIds receivedA = seedSimpleOrder(
                merchantA, locA, null, OrderFulfillmentType.EXPRESS, OrderStatus.RECEIVED,
                longExpired, null, null, null);
        OrderIds receivedBlockedB = seedSimpleOrder(
                merchantB, locB, null, OrderFulfillmentType.EXPRESS, OrderStatus.RECEIVED,
                longExpired.plusSeconds(1), null, null, null);
        jdbc.sql("UPDATE ord_order SET reverse_status = 'APPLIED' WHERE merchant_id = ? AND id = ?")
                .params(merchantB, receivedBlockedB.itemId())
                .update();

        // 超期未自提单（merchantA 与 merchantB 各一笔超期，merchantA 另有一笔未来自提单）
        OrderIds overduePickupA = seedSimpleOrder(
                merchantA, locA, locA, OrderFulfillmentType.PICKUP, OrderStatus.PAID,
                null, yesterday, LocalTime.of(9, 0), LocalTime.of(10, 0));
        OrderIds futurePickupA = seedSimpleOrder(
                merchantA, locA, locA, OrderFulfillmentType.PICKUP, OrderStatus.PAID,
                null, tomorrow, LocalTime.of(9, 0), LocalTime.of(10, 0));
        OrderIds overduePickupB = seedSimpleOrder(
                merchantB, locB, locB, OrderFulfillmentType.PICKUP, OrderStatus.PAID,
                null, yesterday, LocalTime.of(9, 0), LocalTime.of(10, 0));

        int completed = orderTimerScanService.scanAutoCompleteOrders();
        assertThat(completed).isGreaterThanOrEqualTo(1);

        int marked = orderTimerScanService.scanPickupOverdueOrders();
        assertThat(marked).isGreaterThanOrEqualTo(2);
        // 再次扫描幂等，不重复写操作日志
        orderTimerScanService.scanPickupOverdueOrders();

        MerchantContext.runAs(merchantA, () -> {
            assertThat(orderMapper.selectShopOrderByIdOnly(receivedA.shopId()).getStatus())
                    .isEqualTo(OrderStatus.COMPLETED);
            assertThat(orderMapper.selectPayOrderById(receivedA.payId()).getStatus())
                    .isEqualTo(OrderStatus.COMPLETED);
            assertThat(orderMapper.selectShopOrderByIdOnly(overduePickupA.shopId()).getStatusEx())
                    .isEqualTo(OrderTimerConvert.STATUS_EX_PICKUP_OVERDUE);
            assertThat(orderMapper.selectShopOrderByIdOnly(futurePickupA.shopId()).getStatusEx()).isNull();
            assertThat(logMapper.selectShopLogs(overduePickupA.shopId(), locA)).hasSize(1);
        });
        MerchantContext.runAs(merchantB, () -> {
            assertThat(orderMapper.selectShopOrderByIdOnly(receivedBlockedB.shopId()).getStatus())
                    .isEqualTo(OrderStatus.RECEIVED);
            assertThat(orderMapper.selectShopOrderByIdOnly(overduePickupB.shopId()).getStatusEx())
                    .isEqualTo(OrderTimerConvert.STATUS_EX_PICKUP_OVERDUE);
            assertThat(logMapper.selectShopLogs(overduePickupB.shopId(), locB)).hasSize(1);
        });
    }

    @Test
    void singleOrderFailureDoesNotAbortOtherOrdersInSameBatch() {
        long brokenMerchant = newMerchant();
        long healthyMerchant = newMerchant();
        long brokenLoc = SEQ.incrementAndGet();
        long healthyLoc = SEQ.incrementAndGet();
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime earliest = now.minusDays(60);

        // 构造一笔缺少 ITEM 明细的异常 SHIPPED 店铺单（触发 OrderAutoConfirmService 抛 BizException）
        OrderIds brokenOrder = seedShopWithoutItem(
                brokenMerchant, brokenLoc, OrderStatus.SHIPPED, earliest);
        // 构造一笔排在其后的正常 SHIPPED 订单（另一商户）
        OrderIds healthyOrder = seedSimpleOrder(
                healthyMerchant, healthyLoc, null, OrderFulfillmentType.EXPRESS, OrderStatus.SHIPPED,
                earliest.plusSeconds(5), null, null, null);

        int confirmed = orderTimerScanService.scanAutoConfirmOrders();
        assertThat(confirmed).isGreaterThanOrEqualTo(1);

        MerchantContext.runAs(brokenMerchant, () -> {
            assertThat(orderMapper.selectShopOrderByIdOnly(brokenOrder.shopId()).getStatus())
                    .isEqualTo(OrderStatus.SHIPPED);
        });
        MerchantContext.runAs(healthyMerchant, () -> {
            Order shop = orderMapper.selectShopOrderByIdOnly(healthyOrder.shopId());
            Order pay = orderMapper.selectPayOrderById(healthyOrder.payId());
            assertThat(shop.getStatus()).isEqualTo(OrderStatus.RECEIVED);
            assertThat(shop.getReceiveType()).isEqualTo(OrderTimerConvert.RECEIVE_TYPE_AUTO_TIMEOUT);
            assertThat(pay.getStatus()).isEqualTo(OrderStatus.RECEIVED);
        });
    }

    private long newMerchant() {
        long merchantId = SEQ.incrementAndGet();
        ensureMerchant(merchantId);
        createdMerchants.add(merchantId);
        return merchantId;
    }

    private OrderIds seedShopWithoutItem(
            long merchantId,
            long locationId,
            OrderStatus status,
            LocalDateTime expiredAt) {
        LocalDateTime now = LocalDateTime.now(clock);
        long customerId = SEQ.incrementAndGet();
        long memberId = SEQ.incrementAndGet();
        return MerchantContext.callAs(merchantId, () -> {
            long payId = idGenerator.nextId();
            long shopId = idGenerator.nextId();

            Order pay = buildBaseOrder(payId, orderNoGenerator.next(), OrderLevel.PAY, null, null,
                    customerId, memberId, null, null, null, 1, 1000L, 1000L,
                    status, expiredAt, null, null, null, now);
            orderMapper.insertPayOrder(pay);

            Order shop = buildBaseOrder(shopId, orderNoGenerator.next(), OrderLevel.SHOP, payId, payId,
                    customerId, memberId, locationId, null, OrderFulfillmentType.EXPRESS.name(),
                    1, 1000L, 1000L, status, expiredAt, null, null, null, now);
            orderMapper.insertShopOrder(shop);
            return new OrderIds(payId, shopId, 0L);
        });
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

            Order pay = buildBaseOrder(payId, orderNoGenerator.next(), OrderLevel.PAY, null, null,
                    customerId, memberId, null, null, null, 2, 4000L, 4000L,
                    status, expiredAt, null, null, null, now);
            orderMapper.insertPayOrder(pay);

            Order shop = buildBaseOrder(shopId, orderNoGenerator.next(), OrderLevel.SHOP, payId, payId,
                    customerId, memberId, locationId, pickupLocationId, fulfillmentType.name(),
                    2, 4000L, 4000L, status, expiredAt, pickupDate, slotStart, slotEnd, now);
            orderMapper.insertShopOrder(shop);

            Order item = buildBaseOrder(itemId, orderNoGenerator.next(), OrderLevel.ITEM, shopId, payId,
                    customerId, memberId, locationId, null, fulfillmentType.name(),
                    2, 4000L, 4000L, status, null, null, null, null, now);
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
                .title("定时接线测试商品")
                .imageKey("img/timer-wiring.png")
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
        order.setPromotionAmount(0L);
        order.setPointsUsed(0);
        order.setPointsAmount(0L);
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

    private static MessageView messageOf(String payload) {
        MessageView view = mock(MessageView.class);
        MessageId msgId = mock(MessageId.class);
        when(msgId.toString()).thenReturn("msg-wiring-" + SEQ.incrementAndGet());
        when(view.getMessageId()).thenReturn(msgId);
        when(view.getBody()).thenReturn(ByteBuffer.wrap(payload.getBytes(StandardCharsets.UTF_8)));
        return view;
    }

    private record OrderIds(long payId, long shopId, long itemId) {
    }
}
