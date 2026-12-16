package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.app.customer.CustomerTestSupport;
import com.chainstore.inventory.api.InventoryErrorCode;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.store.api.StoreErrorCode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Timeout(45)
class MallOrderCapacityRaceTest extends CustomerTestSupport {

    private static final AtomicLong MERCHANTS = new AtomicLong(11920000L);

    private final long merchant = MERCHANTS.incrementAndGet();
    private final long store = merchant * 100;
    private final long warehouse = store + 1;
    private final long skuA = store + 2;
    private final long skuB = store + 3;
    private final HttpClient http = HttpClient.newHttpClient();

    private String shop;
    private Session customerA;
    private Session customerB;
    private LocalDate pickupDate;

    @LocalServerPort
    int port;

    @BeforeEach
    void setup() throws Exception {
        shop = createShop(merchant, "ACTIVE");
        customerA = login(shop, newPhone());
        customerB = login(shop, newPhone());
        pickupDate = LocalDate.now(clock).plusDays(2);
        jdbc.sql("UPDATE plat_merchant SET inventory_mode='SHARED', pickup_enabled=1, express_enabled=1 WHERE id=?")
                .param(merchant).update();
        jdbc.sql("""
                INSERT INTO plat_merchant_setting (merchant_id, unpaid_cancel_minutes, created_at, updated_at)
                VALUES (?, 37, NOW(3), NOW(3))
                """).param(merchant).update();
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled,
                    status, created_at, updated_at)
                VALUES (?, ?, 'STORE', 0, '自提店', 'pickup', 1, 'ACTIVE', NOW(3), NOW(3)),
                       (?, ?, 'WAREHOUSE', 1, '总部仓', 'hq', 0, 'ACTIVE', NOW(3), NOW(3))
                """).params(store, merchant, warehouse, merchant).update();
    }

    @AfterEach
    void cleanup() {
        http.close();
        for (String table : List.of(
                "sys_mq_outbox",
                "ord_order_operate_log",
                "ord_item_snapshot",
                "ord_order",
                "inv_stock_ledger",
                "inv_sku_stock",
                "store_pickup_slot_reservation",
                "store_pickup_slot_booking",
                "store_pickup_slot_rule",
                "store_location",
                "prd_sku",
                "prd_product",
                "mbr_member",
                "plat_merchant_setting")) {
            jdbc.sql("DELETE FROM " + table + " WHERE merchant_id=?").param(merchant).update();
        }
        jdbc.sql("DELETE FROM plat_merchant WHERE id=?").param(merchant).update();
    }

    @Test
    void twoCustomersRacingForLastStockUnitProducesSingleWinnerWithoutResiduals() throws Exception {
        insertPickupSlotRule(5);
        insertProduct(skuA, "蛋糕A", 1);

        List<AttemptOutcome> outcomes = runRace(
                new RaceParticipant(customerA, skuA, UUID.randomUUID().toString()),
                new RaceParticipant(customerB, skuA, UUID.randomUUID().toString()));

        RaceResult result = classifyOutcomes(
                outcomes,
                Set.of(OrderErrorCode.STOCK_NOT_ENOUGH.code(), InventoryErrorCode.STOCK_NOT_ENOUGH.code()));

        assertWinnerAndZeroLoserResiduals(result, 0, 5);
        assertThat(stockAvailable(skuA)).isZero();
    }

    @Test
    void twoCustomersRacingForLastPickupSlotProducesSingleWinnerWithoutResiduals() throws Exception {
        insertPickupSlotRule(1);
        insertProduct(skuA, "蛋糕A", 5);
        insertProduct(skuB, "蛋糕B", 5);

        List<AttemptOutcome> outcomes = runRace(
                new RaceParticipant(customerA, skuA, UUID.randomUUID().toString()),
                new RaceParticipant(customerB, skuB, UUID.randomUUID().toString()));

        RaceResult result = classifyOutcomes(
                outcomes,
                Set.of(StoreErrorCode.PICKUP_SLOT_FULL.code(), OrderErrorCode.PICKUP_SLOT_UNAVAILABLE.code()));

        assertWinnerAndZeroLoserResiduals(result, 4, 1);
        assertThat(stockAvailable(result.winner().skuId())).isEqualTo(4);
        assertThat(stockAvailable(result.loser().skuId())).isEqualTo(5);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM inv_stock_ledger WHERE merchant_id=? AND sku_id=?")
                .params(merchant, result.loser().skuId()).query(Integer.class).single()).isZero();
    }

    private List<AttemptOutcome> runRace(RaceParticipant first, RaceParticipant second) throws Exception {
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        Callable<AttemptOutcome> firstCall = () -> submitAtBarrier(barrier, first);
        Callable<AttemptOutcome> secondCall = () -> submitAtBarrier(barrier, second);
        try {
            var left = pool.submit(firstCall);
            var right = pool.submit(secondCall);
            return List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    private AttemptOutcome submitAtBarrier(CyclicBarrier barrier, RaceParticipant participant) throws Exception {
        barrier.await(5, TimeUnit.SECONDS);
        HttpResponse<String> response = sendOrderCreate(
                participant.session().bearer(),
                participant.idempotencyKey(),
                directPickupBody(participant.skuId()));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode payload = json.readTree(response.body());
        return new AttemptOutcome(participant, payload.get("code").asInt(), payload.get("data"), response.body());
    }

    private RaceResult classifyOutcomes(List<AttemptOutcome> outcomes, Set<Integer> expectedRejectionCodes) {
        List<AttemptOutcome> winners = outcomes.stream().filter(o -> o.code() == 0).toList();
        List<AttemptOutcome> losers = outcomes.stream().filter(o -> o.code() != 0).toList();
        assertThat(winners).as("并发竞争应且仅应有一笔成功: %s", outcomes).hasSize(1);
        assertThat(losers).as("并发竞争应且仅应有一笔业务拒绝: %s", outcomes).hasSize(1);

        AttemptOutcome winner = winners.getFirst();
        AttemptOutcome loser = losers.getFirst();
        assertThat(loser.code()).as("败者应返回明确业务拒绝码，实际响应: %s", loser.rawBody())
                .isIn(expectedRejectionCodes);
        assertThat(winner.participant().session().customerId())
                .isNotEqualTo(loser.participant().session().customerId());
        return new RaceResult(winner.participant(), loser.participant(), winner.data());
    }

    private void assertWinnerAndZeroLoserResiduals(
            RaceResult result,
            int expectedWinnerStockAfter,
            int expectedSlotCapacity) {
        JsonNode data = result.winnerData();
        long winnerCustomerId = result.winner().session().customerId();
        long loserCustomerId = result.loser().session().customerId();
        long winnerSkuId = result.winner().skuId();

        assertThat(data.get("status").asString()).isEqualTo("CREATED");
        assertThat(data.get("payAmount").asInt()).isEqualTo(100);
        assertThat(data.get("payOrderId").isString()).isTrue();
        assertThat(data.get("shopOrderId").isString()).isTrue();
        assertThat(data.get("expiredAt").isNull()).isFalse();

        long payOrderId = Long.parseLong(data.get("payOrderId").asString());
        long shopOrderId = Long.parseLong(data.get("shopOrderId").asString());
        String payOrderNo = data.get("payOrderNo").asString();
        String shopOrderNo = data.get("shopOrderNo").asString();
        assertThat(payOrderNo).matches("[0-9]{18}");
        assertThat(shopOrderNo).matches("[0-9]{18}").isNotEqualTo(payOrderNo);

        // 1. 会员归属：仅胜者落库，败者事务回滚无残留
        List<Long> memberCustomerIds = jdbc.sql("SELECT customer_id FROM mbr_member WHERE merchant_id=?")
                .param(merchant).query(Long.class).list();
        assertThat(memberCustomerIds).containsExactly(winnerCustomerId);
        long winnerMemberId = jdbc.sql("SELECT id FROM mbr_member WHERE merchant_id=? AND customer_id=?")
                .params(merchant, winnerCustomerId).query(Long.class).single();

        // 2. 三级订单（PAY / SHOP / ITEM）与败者零订单
        List<Long> payOrderIds = jdbc.sql("""
                SELECT id FROM ord_order
                WHERE merchant_id=? AND level='PAY' AND order_no=? AND customer_id=? AND member_id=?
                    AND status='CREATED' AND pay_amount=100
                    AND expired_at=DATE_ADD(created_at, INTERVAL 37 MINUTE)
                """).params(merchant, payOrderNo, winnerCustomerId, winnerMemberId).query(Long.class).list();
        assertThat(payOrderIds).containsExactly(payOrderId);

        LocalDateTime payExpiry = jdbc.sql("SELECT expired_at FROM ord_order WHERE merchant_id=? AND level='PAY' AND id=?")
                .params(merchant, payOrderId).query(LocalDateTime.class).single();
        assertThat(OffsetDateTime.parse(data.get("expiredAt").asString()).toLocalDateTime())
                .isEqualTo(payExpiry.truncatedTo(ChronoUnit.SECONDS));

        List<Long> shopOrderIds = jdbc.sql("""
                SELECT id FROM ord_order
                WHERE merchant_id=? AND level='SHOP' AND order_no=? AND parent_order_id=? AND pay_order_id=?
                    AND customer_id=? AND member_id=? AND status='CREATED' AND pay_amount=100
                    AND pickup_location_id=? AND location_id=? AND pickup_date=?
                    AND pickup_slot_start=? AND pickup_slot_end=? AND expired_at=?
                """).params(merchant, shopOrderNo, payOrderId, payOrderId, winnerCustomerId, winnerMemberId,
                store, warehouse, pickupDate, LocalTime.of(10, 0), LocalTime.of(11, 0), payExpiry)
                .query(Long.class).list();
        assertThat(shopOrderIds).containsExactly(shopOrderId);

        List<Long> itemOrderIds = jdbc.sql("""
                SELECT id FROM ord_order
                WHERE merchant_id=? AND level='ITEM' AND parent_order_id=? AND pay_order_id=?
                    AND customer_id=? AND member_id=? AND status='CREATED' AND pay_amount=100
                """).params(merchant, shopOrderId, payOrderId, winnerCustomerId, winnerMemberId)
                .query(Long.class).list();
        assertThat(itemOrderIds).hasSize(1);
        long itemOrderId = itemOrderIds.getFirst();

        assertThat(jdbc.sql("SELECT level FROM ord_order WHERE merchant_id=? AND level IN ('PAY','SHOP','ITEM')")
                .param(merchant).query(String.class).list()).containsExactlyInAnyOrder("PAY", "SHOP", "ITEM");
        assertThat(jdbc.sql("""
                SELECT COUNT(*) FROM ord_order
                WHERE merchant_id=? AND level IN ('PAY','SHOP','ITEM') AND customer_id=?
                """).params(merchant, loserCustomerId).query(Integer.class).single()).isZero();

        // 3. 商品快照仅有一条
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_item_snapshot WHERE merchant_id=?")
                .param(merchant).query(Integer.class).single()).isOne();

        // 4. 库存流水仅胜者一笔
        List<StockLedgerRow> stockLedgers = jdbc.sql("""
                SELECT location_id, sku_id, change_qty, balance_after, biz_type, biz_no
                FROM inv_stock_ledger WHERE merchant_id=?
                """).param(merchant)
                .query((rs, rowNum) -> new StockLedgerRow(
                        rs.getLong("location_id"),
                        rs.getLong("sku_id"),
                        rs.getInt("change_qty"),
                        rs.getInt("balance_after"),
                        rs.getString("biz_type"),
                        rs.getString("biz_no")))
                .list();
        assertThat(stockLedgers).containsExactly(new StockLedgerRow(
                warehouse, winnerSkuId, -1, expectedWinnerStockAfter, "ORDER_DEDUCT", shopOrderNo));

        // 5. 自提时段占用与预约仅胜者一笔
        List<SlotBookingRow> slotBookings = jdbc.sql("""
                SELECT location_id, slot_date, slot_start, capacity, booked
                FROM store_pickup_slot_booking WHERE merchant_id=?
                """).param(merchant)
                .query((rs, rowNum) -> new SlotBookingRow(
                        rs.getLong("location_id"),
                        rs.getDate("slot_date").toLocalDate(),
                        rs.getTime("slot_start").toLocalTime(),
                        rs.getInt("capacity"),
                        rs.getInt("booked")))
                .list();
        assertThat(slotBookings).containsExactly(new SlotBookingRow(
                store, pickupDate, LocalTime.of(10, 0), expectedSlotCapacity, 1));

        List<SlotReservationRow> slotReservations = jdbc.sql("""
                SELECT location_id, slot_date, slot_start, biz_no, status
                FROM store_pickup_slot_reservation WHERE merchant_id=?
                """).param(merchant)
                .query((rs, rowNum) -> new SlotReservationRow(
                        rs.getLong("location_id"),
                        rs.getDate("slot_date").toLocalDate(),
                        rs.getTime("slot_start").toLocalTime(),
                        rs.getString("biz_no"),
                        rs.getString("status")))
                .list();
        assertThat(slotReservations).containsExactly(new SlotReservationRow(
                store, pickupDate, LocalTime.of(10, 0), shopOrderNo, "RESERVED"));

        // 6. 操作日志仅胜者三级订单三条，无败者残留
        assertThat(jdbc.sql("SELECT order_id FROM ord_order_operate_log WHERE merchant_id=?")
                .param(merchant).query(Long.class).list())
                .containsExactlyInAnyOrder(payOrderId, shopOrderId, itemOrderId);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order_operate_log WHERE merchant_id=? AND operator_id=?")
                .params(merchant, loserCustomerId).query(Integer.class).single()).isZero();

        // 7. 超时取消延时消息仅胜者一条（无 0 元单 order-paid 误发），且 deliver_at 与支付单过期时间一致
        List<OutboxRow> outboxRows = jdbc.sql("""
                SELECT topic, msg_key, deliver_at FROM sys_mq_outbox
                WHERE merchant_id=? AND topic IN ('order-paid', 'order-unpaid-timeout')
                """).param(merchant)
                .query((rs, rowNum) -> new OutboxRow(
                        rs.getString("topic"),
                        rs.getString("msg_key"),
                        rs.getObject("deliver_at", LocalDateTime.class)))
                .list();
        assertThat(outboxRows).containsExactly(new OutboxRow(
                "order-unpaid-timeout", "order-unpaid-timeout:" + payOrderNo, payExpiry));
    }

    private void insertPickupSlotRule(int capacityPerSlot) {
        jdbc.sql("""
                INSERT INTO store_pickup_slot_rule (id, merchant_id, location_id, weekdays, start_time, end_time,
                    slot_minutes, capacity_per_slot, created_at, updated_at)
                VALUES (?, ?, ?, '1,2,3,4,5,6,7', '10:00', '12:00', 60, ?, NOW(3), NOW(3))
                """).params(store, merchant, store, capacityPerSlot).update();
    }

    private void insertProduct(long id, String title, int initialStock) {
        jdbc.sql("""
                INSERT INTO prd_product (id, merchant_id, owner_type, location_id, source_product_id, category_id, title,
                    image_keys, detail_html, fulfillment_type, presale_lead_minutes, freight_template_id, status, created_at, updated_at)
                VALUES (?, ?, 'HQ', 0, 0, 1, ?, '[]', '', 'BOTH', 60, ?, 'ON_SALE', NOW(3), NOW(3))
                """).params(id, merchant, title, store).update();
        jdbc.sql("""
                INSERT INTO prd_sku (id, merchant_id, product_id, owner_type, location_id, source_sku_id,
                    spec_json, spec_text, price, status, created_at, updated_at)
                VALUES (?, ?, ?, 'HQ', 0, 0, '{"尺寸":"6寸"}', '6寸', 100, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, merchant, id).update();
        jdbc.sql("""
                INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, NOW(3), NOW(3))
                """).params(id, merchant, warehouse, id, initialStock).update();
    }

    private int stockAvailable(long skuId) {
        return jdbc.sql("SELECT available FROM inv_sku_stock WHERE merchant_id=? AND sku_id=?")
                .params(merchant, skuId).query(Integer.class).single();
    }

    private String directPickupBody(long skuId) {
        return """
                {"storeId":"%d","items":[{"hqSkuId":"%d","qty":1}],"fulfillmentType":"PICKUP",
                 "pickupDate":"%s","pickupSlotStart":"10:00","pickupSlotEnd":"11:00"}
                """.formatted(store, skuId, pickupDate);
    }

    private HttpResponse<String> sendOrderCreate(String bearer, String idempotencyKey, String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + mall(shop, "/orders")))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("Authorization", bearer)
                .header("Idempotency-Key", idempotencyKey)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private record RaceParticipant(Session session, long skuId, String idempotencyKey) {
    }

    private record AttemptOutcome(RaceParticipant participant, int code, JsonNode data, String rawBody) {
    }

    private record RaceResult(RaceParticipant winner, RaceParticipant loser, JsonNode winnerData) {
    }

    private record StockLedgerRow(
            long locationId, long skuId, int changeQty, int balanceAfter, String bizType, String bizNo) {
    }

    private record SlotBookingRow(
            long locationId, LocalDate slotDate, LocalTime slotStart, int capacitySnapshot, int booked) {
    }

    private record SlotReservationRow(
            long locationId, LocalDate slotDate, LocalTime slotStart, String bizNo, String status) {
    }

    private record OutboxRow(String topic, String msgKey, LocalDateTime deliverAt) {
    }
}
