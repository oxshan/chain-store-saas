package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.inventory.api.StockAlertSummaryApi;
import com.chainstore.member.api.MemberStatsApi;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.enums.OrderFulfillmentType;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * F20-1 商户后台概况首页后端聚合接口真实随机端口 HTTP + Testcontainers 集成测试。
 *
 * <p>覆盖：待处理与各列表筛选口径 100% 对齐、独立库存与共享库存模式、Asia/Shanghai 跨日边界（含 CLOSED 计入今日支付）、
 * 0 单客单价不除零、多门店补零与排序（orderCount 倒序 + locationId 升序）、门店权限隔离、越权/跨商户 locationId 不泄露、
 * 跨商户隔离与 JSON 序列化类型检查。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Timeout(60)
class MerchantDashboardIntegrationTest extends IntegrationTest {

    // 固定业务时刻：2026-12-19 14:30:00 +08:00 (Asia/Shanghai)
    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-19T06:30:00Z");
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 19);
    private static final LocalDate YESTERDAY = TODAY.minusDays(1);
    private static final LocalDate TOMORROW = TODAY.plusDays(1);

    private static final AtomicLong SEQ = new AtomicLong(
            ThreadLocalRandom.current().nextLong(50_000_000L, 80_000_000L) * 1000);

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedDashboardTestClock() {
            return Clock.fixed(FIXED_INSTANT, SHANGHAI);
        }
    }

    @Autowired JdbcClient jdbc;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired JsonMapper json;
    @Autowired StockAlertSummaryApi stockAlertSummaryApi;
    @Autowired MemberStatsApi memberStatsApi;
    @LocalServerPort int port;

    private final HttpClient http = HttpClient.newHttpClient();

    private static long nextId() {
        return SEQ.incrementAndGet();
    }

    @Test
    void pendingAndTodayMetricsMatchListEndpointsInPerStoreModeWithShanghaiDayBoundsAndJsonTypes() throws Exception {
        long merchantA = newMerchant("PER_STORE");
        long merchantB = newMerchant("PER_STORE");

        long store1 = newLocation(merchantA, "STORE", false, "静安店");
        long store2 = newLocation(merchantA, "STORE", false, "徐汇店");
        long store3 = newLocation(merchantA, "STORE", false, "陆家嘴店");
        long storeB = newLocation(merchantB, "STORE", false, "他商门店");

        long customer1 = newCustomer("买家一");
        long customer2 = newCustomer("买家二");
        long customer3 = newCustomer("买家三");
        long customer4 = newCustomer("买家四");

        // ---------- 商户 A 会员（覆盖 Asia/Shanghai 00:00 跨日边界） ----------
        insertMember(merchantA, customer1, LocalDateTime.of(YESTERDAY, LocalTime.of(23, 59, 59, 999_000_000)));
        insertMember(merchantA, customer2, LocalDateTime.of(TODAY, LocalTime.of(0, 0, 0)));
        insertMember(merchantA, customer3, LocalDateTime.of(TODAY, LocalTime.of(14, 29, 59)));
        insertMember(merchantA, customer4, LocalDateTime.of(TOMORROW, LocalTime.of(0, 0, 0)));

        // ---------- 商户 A Store 1 订单 ----------
        // 1) 待发货快递 PAID（今日支付 5000）
        insertShopOrder(merchantA, store1, null, customer1, OrderFulfillmentType.EXPRESS, OrderStatus.PAID,
                5000L, LocalDateTime.of(TODAY, LocalTime.of(8, 0, 0)), null, null);
        // 2) 待发货快递 PAID（昨日 23:59:59.999 支付 -> 计入待发货，不计入今日）
        insertShopOrder(merchantA, store1, null, customer1, OrderFulfillmentType.EXPRESS, OrderStatus.PAID,
                7000L, LocalDateTime.of(YESTERDAY, LocalTime.of(23, 59, 59, 999_000_000)), null, null);
        // 3) 待发货快递 PAID（次日 00:00:00 支付 -> 计入待发货，不计入今日）
        insertShopOrder(merchantA, store1, null, customer1, OrderFulfillmentType.EXPRESS, OrderStatus.PAID,
                9000L, LocalDateTime.of(TOMORROW, LocalTime.of(0, 0, 0)), null, null);
        // 4) 待自提 PICKUP PAID 且已超期（今日 14:29:59 < 14:30:00；今日 00:00:00 支付 3000 -> 计入待自提 + 超期 + 今日）
        insertShopOrder(merchantA, store1, store1, customer1, OrderFulfillmentType.PICKUP, OrderStatus.PAID,
                3000L, LocalDateTime.of(TODAY, LocalTime.of(0, 0, 0)), TODAY, LocalTime.of(14, 29, 59));
        // 5) 待自提 PICKUP PAID 未超期（今日 14:30:00 == 当前时刻，不超期；今日 10:00 支付 2000 -> 计入待自提 + 今日）
        insertShopOrder(merchantA, store1, store1, customer1, OrderFulfillmentType.PICKUP, OrderStatus.PAID,
                2000L, LocalDateTime.of(TODAY, LocalTime.of(10, 0, 0)), TODAY, LocalTime.of(14, 30, 0));
        // 6) 已发货 EXPRESS SHIPPED（今日支付 4000 -> 计入今日）
        long shippedShop1 = insertShopOrder(merchantA, store1, null, customer1, OrderFulfillmentType.EXPRESS,
                OrderStatus.SHIPPED, 4000L, LocalDateTime.of(TODAY, LocalTime.of(11, 0, 0)), null, null);
        // 7) 已收货 EXPRESS RECEIVED（今日支付 6000 -> 计入今日）
        insertShopOrder(merchantA, store1, null, customer1, OrderFulfillmentType.EXPRESS, OrderStatus.RECEIVED,
                6000L, LocalDateTime.of(TODAY, LocalTime.of(12, 0, 0)), null, null);
        // 8) 已完成 EXPRESS COMPLETED（今日支付 8000 -> 计入今日）
        insertShopOrder(merchantA, store1, null, customer1, OrderFulfillmentType.EXPRESS, OrderStatus.COMPLETED,
                8000L, LocalDateTime.of(TODAY, LocalTime.of(13, 0, 0)), null, null);
        // 9) 已退款关闭 EXPRESS CLOSED（今日支付 10000 -> 标准电商今日付款口径，计入今日！）
        insertShopOrder(merchantA, store1, null, customer1, OrderFulfillmentType.EXPRESS, OrderStatus.CLOSED,
                10000L, LocalDateTime.of(TODAY, LocalTime.of(13, 30, 0)), null, null);
        // 10) 未支付 CREATED / 未支付取消 CANCELED（pay_time = NULL -> 不计入任何待处理或今日）
        insertShopOrder(merchantA, store1, null, customer1, OrderFulfillmentType.EXPRESS, OrderStatus.CREATED,
                99999L, null, null, null);
        insertShopOrder(merchantA, store1, null, customer1, OrderFulfillmentType.EXPRESS, OrderStatus.CANCELED,
                88888L, null, null, null);

        // ---------- 商户 A Store 2 订单 ----------
        // 1) 待自提 PICKUP PAID 昨日超期（昨日支付 1500 -> 计入待自提 + 超期，不计入今日）
        insertShopOrder(merchantA, store2, store2, customer2, OrderFulfillmentType.PICKUP, OrderStatus.PAID,
                1500L, LocalDateTime.of(YESTERDAY, LocalTime.of(15, 0, 0)), YESTERDAY, LocalTime.of(18, 0, 0));
        // 2) 今日已支付 SHIPPED 两单（2500 + 3500 = 6000）
        long shippedShop2 = insertShopOrder(merchantA, store2, null, customer2, OrderFulfillmentType.EXPRESS,
                OrderStatus.SHIPPED, 2500L, LocalDateTime.of(TODAY, LocalTime.of(9, 0, 0)), null, null);
        insertShopOrder(merchantA, store2, null, customer2, OrderFulfillmentType.EXPRESS, OrderStatus.SHIPPED,
                3500L, LocalDateTime.of(TODAY, LocalTime.of(9, 30, 0)), null, null);

        // ---------- 商户 A 售后 ----------
        insertAfterSale(merchantA, shippedShop1, store1, "PENDING_REVIEW");
        insertAfterSale(merchantA, shippedShop1, store1, "PENDING_RETURN");
        insertAfterSale(merchantA, shippedShop1, store1, "REJECTED");
        insertAfterSale(merchantA, shippedShop2, store2, "PENDING_REVIEW");
        insertAfterSale(merchantA, shippedShop2, store2, "PENDING_REVIEW");

        // ---------- 商户 A 库存（独立库存模式） ----------
        insertStock(merchantA, store1, nextId(), 5, 5, false);   // 预警（临界 available == warn_threshold）
        insertStock(merchantA, store1, nextId(), 0, 10, false);  // 预警
        insertStock(merchantA, store1, nextId(), 6, 5, false);   // 正常
        insertStock(merchantA, store1, nextId(), 0, 0, false);   // warn_threshold = 0 关闭预警
        insertStock(merchantA, store1, nextId(), 1, 5, true);    // 软删除不计入
        insertStock(merchantA, store2, nextId(), 2, 3, false);   // 预警

        // ---------- 商户 B 干扰数据（不得影响商户 A） ----------
        insertMember(merchantB, customer1, LocalDateTime.of(TODAY, LocalTime.of(10, 0, 0)));
        insertMember(merchantB, customer2, LocalDateTime.of(TODAY, LocalTime.of(11, 0, 0)));
        long shopB = insertShopOrder(merchantB, storeB, null, customer1, OrderFulfillmentType.EXPRESS,
                OrderStatus.PAID, 77777L, LocalDateTime.of(TODAY, LocalTime.of(10, 0, 0)), null, null);
        insertShopOrder(merchantB, storeB, storeB, customer1, OrderFulfillmentType.PICKUP, OrderStatus.PAID,
                66666L, LocalDateTime.of(TODAY, LocalTime.of(10, 0, 0)), YESTERDAY, LocalTime.of(10, 0, 0));
        insertAfterSale(merchantB, shopB, storeB, "PENDING_REVIEW");
        insertStock(merchantB, storeB, nextId(), 0, 9, false);

        String ownerA = merchantToken(merchantA);
        JsonNode overview = getJson("/api/merchant/v1/dashboard/overview", ownerA);
        assertThat(overview.get("code").asInt()).isEqualTo(0);
        JsonNode data = overview.get("data");
        JsonNode pending = data.get("pending");
        JsonNode today = data.get("today");
        JsonNode storeOrders = data.get("storeOrders");

        // 1. 校验各指标精确值
        // Store 1 待发货 3（含昨/今/明 3 笔 PAID EXPRESS），Store 2 0 -> 合计 3
        assertThat(pending.get("pendingShipmentCount").asLong()).isEqualTo(3L);
        // Store 1 待自提 2 + Store 2 待自提 1 -> 合计 3
        assertThat(pending.get("pendingPickupCount").asLong()).isEqualTo(3L);
        // Store 1 超期 1（14:29:59） + Store 2 超期 1（昨日） -> 合计 2
        assertThat(pending.get("overduePickupCount").asLong()).isEqualTo(2L);
        // Store 1 PENDING_REVIEW 1 + Store 2 PENDING_REVIEW 2 -> 合计 3
        assertThat(pending.get("pendingAfterSaleCount").asLong()).isEqualTo(3L);
        // Store 1 预警 2 + Store 2 预警 1 -> 合计 3
        assertThat(pending.get("stockWarningCount").asLong()).isEqualTo(3L);

        // 今日已支付 SHOP 单（含 CLOSED）：Store 1 有 7 单（5000+3000+2000+4000+6000+8000+10000 = 38000）
        // Store 2 有 2 单（2500+3500 = 6000） -> 合计 9 单，44000 分，客单价 44000 / 9 = 4888 分
        assertThat(today.get("orderCount").asLong()).isEqualTo(9L);
        assertThat(today.get("paidAmount").asLong()).isEqualTo(44000L);
        assertThat(today.get("avgOrderAmount").asLong()).isEqualTo(4888L);
        // 今日新增会员：customer2 (00:00:00) + customer3 (14:29:59) -> 2
        assertThat(today.get("newMemberCount").asLong()).isEqualTo(2L);

        // 2. 与既有列表接口筛选结果 100% 实时交叉核验
        long listPendingShipment = getJson("/api/merchant/v1/orders?fulfillmentType=EXPRESS&status=PAID", ownerA)
                .at("/data/total").asLong();
        long listPendingPickup = getJson("/api/merchant/v1/orders?fulfillmentType=PICKUP&status=PAID", ownerA)
                .at("/data/total").asLong();
        long listOverduePickup = getJson("/api/merchant/v1/orders?pickupOverdue=true", ownerA)
                .at("/data/total").asLong();
        long listPendingAfterSale = getJson("/api/merchant/v1/after-sales?status=PENDING_REVIEW", ownerA)
                .at("/data/total").asLong();
        long listWarningStocks = getJson("/api/merchant/v1/inventory/stocks?lowStockOnly=true", ownerA)
                .at("/data/total").asLong();
        long listTodayMembers = getJson(
                "/api/merchant/v1/members?joinedFrom=2026-12-19&joinedTo=2026-12-19", ownerA)
                .at("/data/total").asLong();

        assertThat(pending.get("pendingShipmentCount").asLong()).isEqualTo(listPendingShipment);
        assertThat(pending.get("pendingPickupCount").asLong()).isEqualTo(listPendingPickup);
        assertThat(pending.get("overduePickupCount").asLong()).isEqualTo(listOverduePickup);
        assertThat(pending.get("pendingAfterSaleCount").asLong()).isEqualTo(listPendingAfterSale);
        assertThat(pending.get("stockWarningCount").asLong()).isEqualTo(listWarningStocks);
        assertThat(today.get("newMemberCount").asLong()).isEqualTo(listTodayMembers);

        // 3. 校验多门店汇总（含 0 单补零 + orderCount 倒序）
        assertThat(storeOrders.size()).isEqualTo(3);
        assertThat(storeOrders.get(0).get("locationId").asString()).isEqualTo(Long.toString(store1));
        assertThat(storeOrders.get(0).get("locationName").asString()).isEqualTo("静安店");
        assertThat(storeOrders.get(0).get("orderCount").asLong()).isEqualTo(7L);
        assertThat(storeOrders.get(0).get("paidAmount").asLong()).isEqualTo(38000L);

        assertThat(storeOrders.get(1).get("locationId").asString()).isEqualTo(Long.toString(store2));
        assertThat(storeOrders.get(1).get("locationName").asString()).isEqualTo("徐汇店");
        assertThat(storeOrders.get(1).get("orderCount").asLong()).isEqualTo(2L);
        assertThat(storeOrders.get(1).get("paidAmount").asLong()).isEqualTo(6000L);

        assertThat(storeOrders.get(2).get("locationId").asString()).isEqualTo(Long.toString(store3));
        assertThat(storeOrders.get(2).get("locationName").asString()).isEqualTo("陆家嘴店");
        assertThat(storeOrders.get(2).get("orderCount").asLong()).isEqualTo(0L);
        assertThat(storeOrders.get(2).get("paidAmount").asLong()).isEqualTo(0L);

        // 4. 校验 JSON 序列化类型：locationId 为字符串，金额与数量为整数
        assertThat(storeOrders.get(0).get("locationId").isString()).isTrue();
        assertThat(storeOrders.get(0).get("orderCount").isIntegralNumber()).isTrue();
        assertThat(storeOrders.get(0).get("paidAmount").isIntegralNumber()).isTrue();
        assertThat(pending.get("pendingShipmentCount").isIntegralNumber()).isTrue();
        assertThat(pending.get("pendingPickupCount").isIntegralNumber()).isTrue();
        assertThat(pending.get("overduePickupCount").isIntegralNumber()).isTrue();
        assertThat(pending.get("pendingAfterSaleCount").isIntegralNumber()).isTrue();
        assertThat(pending.get("stockWarningCount").isIntegralNumber()).isTrue();
        assertThat(today.get("paidAmount").isIntegralNumber()).isTrue();
        assertThat(today.get("orderCount").isIntegralNumber()).isTrue();
        assertThat(today.get("avgOrderAmount").isIntegralNumber()).isTrue();
        assertThat(today.get("newMemberCount").isIntegralNumber()).isTrue();
    }

    @Test
    void sharedInventoryModeCountsHqWarehouseWarningsAndAlignsWithListEndpoints() throws Exception {
        long merchant = newMerchant("SHARED");
        long hqWarehouse = newLocation(merchant, "WAREHOUSE", true, "华东总部仓");
        long store1 = newLocation(merchant, "STORE", false, "人民广场自提点");
        long store2 = newLocation(merchant, "STORE", false, "虹桥自提点");
        long customer = newCustomer("共享模式顾客");

        // 共享库存模式：库存挂在总部仓
        insertStock(merchant, hqWarehouse, nextId(), 1, 5, false);
        insertStock(merchant, hqWarehouse, nextId(), 3, 3, false);
        insertStock(merchant, hqWarehouse, nextId(), 10, 3, false);

        // 快递单：location_id = 总部仓, pickup_location_id = NULL
        insertShopOrder(merchant, hqWarehouse, null, customer, OrderFulfillmentType.EXPRESS, OrderStatus.PAID,
                12000L, LocalDateTime.of(TODAY, LocalTime.of(9, 0, 0)), null, null);
        // 自提单：location_id = 总部仓, pickup_location_id = store1
        insertShopOrder(merchant, hqWarehouse, store1, customer, OrderFulfillmentType.PICKUP, OrderStatus.PAID,
                8000L, LocalDateTime.of(TODAY, LocalTime.of(10, 0, 0)), TODAY, LocalTime.of(12, 0, 0));

        String owner = merchantToken(merchant);
        JsonNode allOverview = getJson("/api/merchant/v1/dashboard/overview", owner).get("data");
        long listWarnings = getJson("/api/merchant/v1/inventory/stocks?lowStockOnly=true", owner)
                .at("/data/total").asLong();
        long listPendingShipment = getJson("/api/merchant/v1/orders?fulfillmentType=EXPRESS&status=PAID", owner)
                .at("/data/total").asLong();
        long listPendingPickup = getJson("/api/merchant/v1/orders?fulfillmentType=PICKUP&status=PAID", owner)
                .at("/data/total").asLong();
        long listOverduePickup = getJson("/api/merchant/v1/orders?pickupOverdue=true", owner)
                .at("/data/total").asLong();

        assertThat(allOverview.at("/pending/stockWarningCount").asLong()).isEqualTo(2L).isEqualTo(listWarnings);
        assertThat(allOverview.at("/pending/pendingShipmentCount").asLong()).isEqualTo(1L).isEqualTo(listPendingShipment);
        assertThat(allOverview.at("/pending/pendingPickupCount").asLong()).isEqualTo(1L).isEqualTo(listPendingPickup);
        assertThat(allOverview.at("/pending/overduePickupCount").asLong()).isEqualTo(1L).isEqualTo(listOverduePickup);
        assertThat(allOverview.at("/today/orderCount").asLong()).isEqualTo(2L);
        assertThat(allOverview.at("/today/paidAmount").asLong()).isEqualTo(20000L);
        assertThat(allOverview.at("/today/avgOrderAmount").asLong()).isEqualTo(10000L);

        // storeOrders 按 orderCount 倒序，同为 1 单按 locationId 升序（hqWarehouse < store1），0 单的 store2 排最后
        JsonNode storeOrders = allOverview.get("storeOrders");
        assertThat(storeOrders.size()).isEqualTo(3);
        assertThat(storeOrders.get(0).get("locationId").asString()).isEqualTo(Long.toString(hqWarehouse));
        assertThat(storeOrders.get(0).get("orderCount").asLong()).isEqualTo(1L);
        assertThat(storeOrders.get(0).get("paidAmount").asLong()).isEqualTo(12000L);
        assertThat(storeOrders.get(1).get("locationId").asString()).isEqualTo(Long.toString(store1));
        assertThat(storeOrders.get(1).get("orderCount").asLong()).isEqualTo(1L);
        assertThat(storeOrders.get(1).get("paidAmount").asLong()).isEqualTo(8000L);
        assertThat(storeOrders.get(2).get("locationId").asString()).isEqualTo(Long.toString(store2));
        assertThat(storeOrders.get(2).get("orderCount").asLong()).isEqualTo(0L);

        // 指定 locationId = 总部仓
        JsonNode hqFiltered = getJson("/api/merchant/v1/dashboard/overview?locationId=" + hqWarehouse, owner)
                .get("data");
        long hqWarnings = getJson(
                "/api/merchant/v1/inventory/stocks?lowStockOnly=true&locationId=" + hqWarehouse, owner)
                .at("/data/total").asLong();
        assertThat(hqFiltered.at("/pending/stockWarningCount").asLong()).isEqualTo(2L).isEqualTo(hqWarnings);
        assertThat(hqFiltered.get("storeOrders").size()).isEqualTo(1);
        assertThat(hqFiltered.at("/storeOrders/0/locationId").asString()).isEqualTo(Long.toString(hqWarehouse));
        assertThat(hqFiltered.at("/storeOrders/0/orderCount").asLong())
                .isEqualTo(hqFiltered.at("/today/orderCount").asLong());
    }

    @Test
    void storeScopeTieBreakingZeroOrdersAndCrossMerchantIsolationAreStrictlyEnforced() throws Exception {
        long merchantA = newMerchant("PER_STORE");
        long merchantB = newMerchant("PER_STORE");

        // 保证 store1 < store2 < store3，用于验证同订单数按 locationId 升序
        long store1 = newLocation(merchantA, "STORE", false, "门店一");
        long store2 = newLocation(merchantA, "STORE", false, "门店二");
        long store3 = newLocation(merchantA, "STORE", false, "门店三（无单）");
        long storeB = newLocation(merchantB, "STORE", false, "B 商户门店");

        long customerA = newCustomer("A 顾客");
        long customerB = newCustomer("B 顾客");

        insertMember(merchantA, customerA, LocalDateTime.of(TODAY, LocalTime.of(9, 0, 0)));
        insertMember(merchantB, customerA, LocalDateTime.of(TODAY, LocalTime.of(9, 0, 0)));
        insertMember(merchantB, customerB, LocalDateTime.of(TODAY, LocalTime.of(10, 0, 0)));

        // Store 1 与 Store 2 今日各 1 单（验证 tie-break：locationId 升序）
        long shop1 = insertShopOrder(merchantA, store1, null, customerA, OrderFulfillmentType.EXPRESS,
                OrderStatus.PAID, 3000L, LocalDateTime.of(TODAY, LocalTime.of(8, 0, 0)), null, null);
        long shop2 = insertShopOrder(merchantA, store2, store2, customerA, OrderFulfillmentType.PICKUP,
                OrderStatus.PAID, 9000L, LocalDateTime.of(TODAY, LocalTime.of(9, 0, 0)), YESTERDAY, LocalTime.of(10, 0, 0));
        insertAfterSale(merchantA, shop1, store1, "PENDING_REVIEW");
        insertAfterSale(merchantA, shop2, store2, "PENDING_REVIEW");
        insertStock(merchantA, store1, nextId(), 1, 5, false);
        insertStock(merchantA, store2, nextId(), 1, 5, false);
        insertStock(merchantA, store2, nextId(), 2, 5, false);

        // B 商户独立数据
        long shopB = insertShopOrder(merchantB, storeB, null, customerB, OrderFulfillmentType.EXPRESS,
                OrderStatus.PAID, 55500L, LocalDateTime.of(TODAY, LocalTime.of(11, 0, 0)), null, null);
        insertAfterSale(merchantB, shopB, storeB, "PENDING_REVIEW");
        insertStock(merchantB, storeB, nextId(), 0, 8, false);

        String ownerA = merchantToken(merchantA);
        String ownerB = merchantToken(merchantB);
        String managerStore1 = staffToken(merchantA, "STORE_MANAGER", store1);
        String clerkStore1 = staffToken(merchantA, "CLERK", store1);
        String unassignedManager = staffToken(merchantA, "STORE_MANAGER");

        // 1. OWNER 查全店：store1 与 store2 同为 1 单，按 locationId 升序排列（store1 在前，store2 在后，0 单 store3 最后）
        JsonNode ownerData = getJson("/api/merchant/v1/dashboard/overview", ownerA).get("data");
        assertThat(ownerData.at("/storeOrders/0/locationId").asString()).isEqualTo(Long.toString(store1));
        assertThat(ownerData.at("/storeOrders/1/locationId").asString()).isEqualTo(Long.toString(store2));
        assertThat(ownerData.at("/storeOrders/2/locationId").asString()).isEqualTo(Long.toString(store3));
        assertThat(ownerData.at("/storeOrders/2/orderCount").asLong()).isZero();

        // 2. OWNER 指定合法 0 单门店 store3：不除零，avgOrderAmount == 0，仅返回 store3
        JsonNode store3Data = getJson("/api/merchant/v1/dashboard/overview?locationId=" + store3, ownerA).get("data");
        assertThat(store3Data.at("/pending/pendingShipmentCount").asLong()).isZero();
        assertThat(store3Data.at("/pending/stockWarningCount").asLong()).isZero();
        assertThat(store3Data.at("/today/orderCount").asLong()).isZero();
        assertThat(store3Data.at("/today/paidAmount").asLong()).isZero();
        assertThat(store3Data.at("/today/avgOrderAmount").asLong()).isZero();
        assertThat(store3Data.at("/today/newMemberCount").asLong()).isEqualTo(1L);
        assertThat(store3Data.get("storeOrders").size()).isEqualTo(1);
        assertThat(store3Data.at("/storeOrders/0/locationId").asString()).isEqualTo(Long.toString(store3));

        // 3. OWNER 指定他商门店 storeB 或不存在门店：交集为空，绝不泄露他商数据
        for (long invalidLoc : new long[]{storeB, 999_999_999_999L}) {
            JsonNode empty = getJson("/api/merchant/v1/dashboard/overview?locationId=" + invalidLoc, ownerA).get("data");
            assertThat(empty.at("/pending/pendingShipmentCount").asLong()).isZero();
            assertThat(empty.at("/pending/pendingPickupCount").asLong()).isZero();
            assertThat(empty.at("/pending/overduePickupCount").asLong()).isZero();
            assertThat(empty.at("/pending/pendingAfterSaleCount").asLong()).isZero();
            assertThat(empty.at("/pending/stockWarningCount").asLong()).isZero();
            assertThat(empty.at("/today/orderCount").asLong()).isZero();
            assertThat(empty.at("/today/paidAmount").asLong()).isZero();
            assertThat(empty.at("/today/avgOrderAmount").asLong()).isZero();
            assertThat(empty.at("/today/newMemberCount").asLong()).isEqualTo(1L);
            assertThat(empty.get("storeOrders").size()).isZero();
        }

        // 4. 店长 / 店员仅可见本店（store1），且数字与列表接口一致
        for (String staffToken : new String[]{managerStore1, clerkStore1}) {
            JsonNode scoped = getJson("/api/merchant/v1/dashboard/overview", staffToken).get("data");
            assertThat(scoped.at("/pending/pendingShipmentCount").asLong()).isEqualTo(1L);
            assertThat(scoped.at("/pending/pendingPickupCount").asLong()).isZero();
            assertThat(scoped.at("/pending/overduePickupCount").asLong()).isZero();
            assertThat(scoped.at("/pending/pendingAfterSaleCount").asLong()).isEqualTo(1L);
            assertThat(scoped.at("/pending/stockWarningCount").asLong()).isEqualTo(1L);
            assertThat(scoped.at("/today/orderCount").asLong()).isEqualTo(1L);
            assertThat(scoped.at("/today/paidAmount").asLong()).isEqualTo(3000L);
            assertThat(scoped.at("/today/avgOrderAmount").asLong()).isEqualTo(3000L);
            assertThat(scoped.at("/today/newMemberCount").asLong()).isEqualTo(1L);
            assertThat(scoped.get("storeOrders").size()).isEqualTo(1);
            assertThat(scoped.at("/storeOrders/0/locationId").asString()).isEqualTo(Long.toString(store1));
        }

        // 店长视角与对应列表接口交叉核对
        assertThat(getJson("/api/merchant/v1/orders?fulfillmentType=EXPRESS&status=PAID", managerStore1)
                .at("/data/total").asLong()).isEqualTo(1L);
        assertThat(getJson("/api/merchant/v1/after-sales?status=PENDING_REVIEW", managerStore1)
                .at("/data/total").asLong()).isEqualTo(1L);
        assertThat(getJson("/api/merchant/v1/inventory/stocks?lowStockOnly=true", managerStore1)
                .at("/data/total").asLong()).isEqualTo(1L);

        // 5. 店长传入非授权同商门店 store2 或他商门店 storeB：交集为空，绝不泄露
        for (long unauthorizedLoc : new long[]{store2, storeB}) {
            JsonNode denied = getJson("/api/merchant/v1/dashboard/overview?locationId=" + unauthorizedLoc, managerStore1)
                    .get("data");
            assertThat(denied.at("/pending/pendingShipmentCount").asLong()).isZero();
            assertThat(denied.at("/pending/pendingPickupCount").asLong()).isZero();
            assertThat(denied.at("/pending/pendingAfterSaleCount").asLong()).isZero();
            assertThat(denied.at("/pending/stockWarningCount").asLong()).isZero();
            assertThat(denied.at("/today/orderCount").asLong()).isZero();
            assertThat(denied.at("/today/paidAmount").asLong()).isZero();
            assertThat(denied.get("storeOrders").size()).isZero();
        }

        // 6. 未分配任何门店的员工：订单/售后/库存全为 0，storeOrders 为空
        JsonNode unassigned = getJson("/api/merchant/v1/dashboard/overview", unassignedManager).get("data");
        assertThat(unassigned.at("/pending/pendingShipmentCount").asLong()).isZero();
        assertThat(unassigned.at("/pending/pendingAfterSaleCount").asLong()).isZero();
        assertThat(unassigned.at("/pending/stockWarningCount").asLong()).isZero();
        assertThat(unassigned.at("/today/orderCount").asLong()).isZero();
        assertThat(unassigned.at("/today/paidAmount").asLong()).isZero();
        assertThat(unassigned.at("/today/newMemberCount").asLong()).isEqualTo(1L);
        assertThat(unassigned.get("storeOrders").size()).isZero();

        // 7. 商户 B 完全隔离（含尝试传 merchantId=A 参数无效，B 商户会员数=2 不受 A 影响）
        JsonNode merchantBData = getJson(
                "/api/merchant/v1/dashboard/overview?merchantId=" + merchantA, ownerB).get("data");
        assertThat(merchantBData.at("/pending/pendingShipmentCount").asLong()).isEqualTo(1L);
        assertThat(merchantBData.at("/pending/pendingPickupCount").asLong()).isZero();
        assertThat(merchantBData.at("/pending/pendingAfterSaleCount").asLong()).isEqualTo(1L);
        assertThat(merchantBData.at("/pending/stockWarningCount").asLong()).isEqualTo(1L);
        assertThat(merchantBData.at("/today/orderCount").asLong()).isEqualTo(1L);
        assertThat(merchantBData.at("/today/paidAmount").asLong()).isEqualTo(55500L);
        assertThat(merchantBData.at("/today/newMemberCount").asLong()).isEqualTo(2L);
        assertThat(merchantBData.get("storeOrders").size()).isEqualTo(1);
        assertThat(merchantBData.at("/storeOrders/0/locationId").asString()).isEqualTo(Long.toString(storeB));

        // 8. 未登录 / C 端顾客 token 返回 401
        assertThat(getRaw("/api/merchant/v1/dashboard/overview", null).statusCode()).isEqualTo(401);
        String customerToken = "Bearer " + tokens.issue(LoginUser.customer(customerA));
        assertThat(getRaw("/api/merchant/v1/dashboard/overview", customerToken).statusCode()).isEqualTo(401);
    }

    @Test
    void crossModuleReadOnlyApisEnforceMerchantContextAndBoundaries() {
        long merchantA = newMerchant("PER_STORE");
        long merchantB = newMerchant("PER_STORE");
        long storeA1 = newLocation(merchantA, "STORE", false, "A-一店");
        long storeA2 = newLocation(merchantA, "STORE", false, "A-二店");
        long storeB1 = newLocation(merchantB, "STORE", false, "B-一店");

        insertStock(merchantA, storeA1, nextId(), 2, 5, false);
        insertStock(merchantA, storeA2, nextId(), 5, 5, false);
        insertStock(merchantB, storeB1, nextId(), 0, 5, false);

        long c1 = newCustomer("边界会员1");
        long c2 = newCustomer("边界会员2");
        LocalDateTime start = LocalDateTime.of(TODAY, LocalTime.MIDNIGHT);
        LocalDateTime end = LocalDateTime.of(TOMORROW, LocalTime.MIDNIGHT);
        insertMember(merchantA, c1, start.minusNanos(1_000_000)); // 23:59:59.999 前一日
        insertMember(merchantA, c2, start);                        // 00:00:00.000 当日含
        insertMember(merchantB, c1, start.plusHours(1));
        insertMember(merchantB, c2, end);                          // 次日 00:00:00 不含

        // 无商户上下文必须拒绝
        assertThatThrownBy(() -> stockAlertSummaryApi.countWarningStocks(null))
                .isInstanceOf(MissingMerchantContextException.class);
        assertThatThrownBy(() -> memberStatsApi.countNewMembers(start, end))
                .isInstanceOf(MissingMerchantContextException.class);

        // StockAlertSummaryApi: null=全商户、空集合=0、限定门店=子集、跨商户隔离
        assertThat(MerchantContext.callAs(merchantA, () -> stockAlertSummaryApi.countWarningStocks(null))).isEqualTo(2L);
        assertThat(MerchantContext.callAs(merchantA, () -> stockAlertSummaryApi.countWarningStocks(java.util.List.of())))
                .isZero();
        assertThat(MerchantContext.callAs(merchantA,
                () -> stockAlertSummaryApi.countWarningStocks(java.util.List.of(storeA1)))).isEqualTo(1L);
        assertThat(MerchantContext.callAs(merchantA,
                () -> stockAlertSummaryApi.countWarningStocks(java.util.List.of(storeB1)))).isZero();
        assertThat(MerchantContext.callAs(merchantB, () -> stockAlertSummaryApi.countWarningStocks(null))).isEqualTo(1L);

        // MemberStatsApi: 半开区间 [start, end) + 跨商户隔离
        assertThat(MerchantContext.callAs(merchantA, () -> memberStatsApi.countNewMembers(start, end))).isEqualTo(1L);
        assertThat(MerchantContext.callAs(merchantB, () -> memberStatsApi.countNewMembers(start, end))).isEqualTo(1L);
    }

    // ---------- 测试数据构造与 HTTP 辅助 ----------

    private HttpResponse<String> getRaw(String path, String authHeader) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .GET();
        if (authHeader != null) {
            builder.header("Authorization", authHeader);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode getJson(String path, String authHeader) throws Exception {
        HttpResponse<String> response = getRaw(path, authHeader);
        assertThat(response.statusCode()).as("GET %s body=%s", path, response.body()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private long newMerchant(String inventoryMode) {
        long merchantId = nextId();
        jdbc.sql("""
                INSERT INTO plat_merchant
                    (id, shop_code, name, business_mode, inventory_mode, inventory_mode_locked, status, created_at, updated_at)
                VALUES (?, ?, ?, 'CHAIN', ?, 0, 'ACTIVE', NOW(3), NOW(3))
                """).params(merchantId, "d" + merchantId, "概况测试商户 " + merchantId, inventoryMode).update();
        return merchantId;
    }

    private long newLocation(long merchantId, String type, boolean hqWarehouse, String name) {
        long id = nextId();
        jdbc.sql("""
                INSERT INTO store_location
                    (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled, status, deleted, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'ACTIVE', 0, NOW(3), NOW(3))
                """).params(id, merchantId, type, hqWarehouse ? 1 : 0, name, "L" + id, "STORE".equals(type) ? 1 : 0)
                .update();
        return id;
    }

    private String staffToken(long merchantId, String role, long... locationIds) {
        long staffId = nextId();
        jdbc.sql("""
                INSERT INTO auth_staff_account (id, phone, password_hash, name, status, created_at, updated_at)
                VALUES (?, ?, NULL, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(staffId, "dash-" + staffId, "测试员工" + staffId).update();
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
                    """).params(nextId(), merchantId, staffId, locId).update();
        }
        return "Bearer " + tokens.issue(LoginUser.merchant(staffId, merchantId, role));
    }

    private long newCustomer(String nickname) {
        long id = nextId();
        String phone = "139" + String.format("%08d", id % 100_000_000L);
        jdbc.sql("""
                INSERT INTO auth_customer (id, phone, nickname, status, created_at, updated_at)
                VALUES (?, ?, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(id, phone, nickname).update();
        return id;
    }

    private void insertMember(long merchantId, long customerId, LocalDateTime joinedAt) {
        jdbc.sql("""
                INSERT INTO mbr_member
                    (id, merchant_id, customer_id, phone_last4, points_balance, total_paid_amount, order_count,
                     joined_at, version, created_at, updated_at)
                VALUES (?, ?, ?, '1234', 0, 0, 0, ?, 0, ?, ?)
                """).params(nextId(), merchantId, customerId, joinedAt, joinedAt, joinedAt).update();
    }

    private long insertShopOrder(
            long merchantId,
            long locationId,
            Long pickupLocationId,
            long customerId,
            OrderFulfillmentType fulfillmentType,
            OrderStatus status,
            long payAmount,
            LocalDateTime payTime,
            LocalDate pickupDate,
            LocalTime pickupSlotEnd) {
        long payId = ids.nextId();
        long shopId = ids.nextId();
        long itemId = ids.nextId();
        long snapshotId = nextId();
        LocalDateTime createdAt = payTime == null ? LocalDateTime.of(TODAY, LocalTime.of(8, 0, 0)) : payTime;
        jdbc.sql("""
                INSERT INTO ord_item_snapshot
                    (id, merchant_id, md5, title, image_key, spec_text, spec_json, options_json,
                     original_price, price, seven_day_return, presale_lead_minutes, detail, created_at, updated_at)
                VALUES (?, ?, MD5(?), '测试商品', 'img/test.png', '默认规格', '{}', '[]', ?, ?, 1, 0, '{}', ?, ?)
                """).params(snapshotId, merchantId, "snap-" + snapshotId, payAmount, payAmount, createdAt, createdAt)
                .update();
        jdbc.sql("""
                INSERT INTO ord_order
                    (id, merchant_id, order_no, level, parent_order_id, pay_order_id, customer_id, member_id,
                     location_id, pickup_location_id, fulfillment_type, snapshot_id, quantity, goods_amount,
                     promotion_amount, points_used, points_amount, freight_amount, pay_amount, status, reverse_status,
                     pickup_date, pickup_slot_start, pickup_slot_end, pay_time, visible, version, created_at, updated_at)
                VALUES
                    (?, ?, ?, 'PAY', NULL, NULL, ?, 1, NULL, NULL, NULL, NULL, 1, ?, 0, 0, 0, 0, ?, ?, NULL,
                     NULL, NULL, NULL, ?, 1, 0, ?, ?),
                    (?, ?, ?, 'SHOP', ?, ?, ?, 1, ?, ?, ?, NULL, 1, ?, 0, 0, 0, 0, ?, ?, 'NONE',
                     ?, ?, ?, ?, 1, 0, ?, ?),
                    (?, ?, ?, 'ITEM', ?, ?, ?, 1, ?, NULL, ?, ?, 1, ?, 0, 0, 0, NULL, ?, ?, 'NONE',
                     NULL, NULL, NULL, ?, NULL, 0, ?, ?)
                """).params(
                payId, merchantId, numbers.next(), customerId, payAmount, payAmount, status.name(), payTime, createdAt, createdAt,
                shopId, merchantId, numbers.next(), payId, payId, customerId, locationId, pickupLocationId,
                fulfillmentType.name(), payAmount, payAmount, status.name(), pickupDate,
                pickupSlotEnd == null ? null : pickupSlotEnd.minusHours(1), pickupSlotEnd, payTime, createdAt, createdAt,
                itemId, merchantId, numbers.next(), shopId, payId, customerId, locationId,
                fulfillmentType.name(), snapshotId, payAmount, payAmount, status.name(), payTime, createdAt, createdAt).update();
        return shopId;
    }

    private void insertAfterSale(long merchantId, long shopOrderId, long locationId, String status) {
        long afterSaleId = ids.nextId();
        long itemOrderId = jdbc.sql(
                        "SELECT id FROM ord_order WHERE merchant_id = ? AND level = 'ITEM' AND parent_order_id = ? LIMIT 1")
                .params(merchantId, shopOrderId)
                .query(Long.class)
                .single();
        jdbc.sql("""
                INSERT INTO ord_after_sale
                    (id, merchant_id, after_sale_no, shop_order_id, location_id, type, status, reason,
                     refund_amount, refund_points, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'RETURN_REFUND', ?, '测试售后', 1000, 0, NOW(3), NOW(3))
                """).params(afterSaleId, merchantId, numbers.next(), shopOrderId, locationId, status).update();
        jdbc.sql("""
                INSERT INTO ord_after_sale_item
                    (id, merchant_id, after_sale_id, item_order_id, quantity, refund_amount, refund_points, created_at, updated_at)
                VALUES (?, ?, ?, ?, 1, 1000, 0, NOW(3), NOW(3))
                """).params(ids.nextId(), merchantId, afterSaleId, itemOrderId).update();
    }

    private void insertStock(
            long merchantId, long locationId, long skuId, int available, int warnThreshold, boolean deleted) {
        jdbc.sql("""
                INSERT INTO inv_sku_stock
                    (id, merchant_id, location_id, sku_id, available, warn_threshold, version, deleted, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, 0, ?, NOW(3), NOW(3))
                """).params(nextId(), merchantId, locationId, skuId, available, warnThreshold, deleted ? 1 : 0).update();
    }
}
