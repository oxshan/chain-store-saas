package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.dto.CreateDeliveryShipmentCmd;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemCmd;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderAddressMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderAddress;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** F14-3 集成测试：双端订单列表/详情、卖家备注、买家确认收货、终态软删及商户/门店/顾客隔离。 */
@Timeout(60)
class OrderQueryIntegrationTest extends IntegrationTest {

    private static final AtomicLong SEQ = new AtomicLong(
            ThreadLocalRandom.current().nextLong(7_000_000L, 9_000_000L) * 1000);

    @Autowired PickupCodeApi pickupCodeApi;
    @Autowired ShipmentApi shipmentApi;
    @Autowired OrderMapper orderMapper;
    @Autowired OrderAddressMapper orderAddressMapper;
    @Autowired ItemSnapshotMapper itemSnapshotMapper;
    @Autowired SnowflakeIdGenerator idGenerator;
    @Autowired OrderNoGenerator orderNoGenerator;
    @Autowired TransactionTemplate txTemplate;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;

    private final List<Long> createdMerchants = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanupOutbox() {
        for (Long merchantId : createdMerchants) {
            jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id = ?").param(merchantId).update();
        }
        createdMerchants.clear();
    }

    @Test
    void merchantOrderListFiltersStoreScopeDetailAndSellerRemark() throws Exception {
        long merchantA = newMerchant();
        long merchantB = newMerchant();
        long store1 = newStore(merchantA, "静安门店");
        long store2 = newStore(merchantA, "徐汇门店");

        String phone1 = uniquePhone();
        String phone2 = uniquePhone();
        long customer1 = newCustomer(phone1, "买家甲");
        long customer2 = newCustomer(phone2, "买家乙");

        String ownerA = merchantToken(merchantA);
        String managerStore1 = staffToken(merchantA, "STORE_MANAGER", store1);
        String clerkStore1 = staffToken(merchantA, "CLERK", store1);
        String ownerB = merchantToken(merchantB);

        // 1. Store 1 EXPRESS 部分发货订单（3 件发 1 件）
        OrderFixture expressPartial = createOrder(
                merchantA, store1, null, customer1, OrderFulfillmentType.EXPRESS, OrderStatus.PAID,
                3, null, null, null, "13800001234",
                "{\"fullReductions\":[{\"activityId\":\"77\",\"discountAmount\":300}],\"fullReductionAmount\":300,\"memberCouponId\":null,\"couponAmount\":0}");
        mvc.perform(post("/api/merchant/v1/orders/{shopOrderId}/shipments", expressPartial.shopId())
                        .header("Authorization", managerStore1)
                        .header("Idempotency-Key", "f14-3-ship-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"companyCode":"SF","waybillNo":"SF90001","items":[{"itemOrderId":"%d","quantity":1}]}
                                """.formatted(expressPartial.itemId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // 2. Store 1 PICKUP 超期自提订单
        LocalDate yesterday = LocalDate.now(clock).minusDays(1);
        OrderFixture pickupOverdue = createOrder(
                merchantA, store1, store1, customer1, OrderFulfillmentType.PICKUP, OrderStatus.PAID,
                1, yesterday, LocalTime.of(10, 0), LocalTime.of(11, 0), null, null);
        PickupCodeDTO pickupCode = MerchantContext.callAs(merchantA,
                () -> pickupCodeApi.createForOrder(pickupOverdue.shopId(), store1));

        // 3. Store 2 PICKUP 未超期自提订单（顾客 2）
        LocalDate tomorrow = LocalDate.now(clock).plusDays(1);
        OrderFixture store2Order = createOrder(
                merchantA, store2, store2, customer2, OrderFulfillmentType.PICKUP, OrderStatus.PAID,
                2, tomorrow, LocalTime.of(14, 0), LocalTime.of(15, 0), null, null);

        // OWNER 可见全部 3 单
        mvc.perform(get("/api/merchant/v1/orders").header("Authorization", ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(3));

        // Store 1 店长仅可见 Store 1 的 2 单
        mvc.perform(get("/api/merchant/v1/orders").header("Authorization", managerStore1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(2));

        // Store 1 店长查 Store 2 列表被拒绝（403）
        mvc.perform(get("/api/merchant/v1/orders")
                        .param("locationId", String.valueOf(store2))
                        .header("Authorization", managerStore1))
                .andExpect(status().isForbidden());

        // 按买家手机号筛选（返回脱敏手机号，不泄露明文手机号）
        MvcResult phoneRes = mvc.perform(get("/api/merchant/v1/orders")
                        .param("buyerPhone", phone1)
                        .header("Authorization", ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.list[0].customerMaskedPhone").value(maskPhone(phone1)))
                .andReturn();
        assertThat(phoneRes.getResponse().getContentAsString()).doesNotContain(phone1);

        // 按 pickupOverdue=true 筛选仅命中超期自提单
        mvc.perform(get("/api/merchant/v1/orders")
                        .param("pickupOverdue", "true")
                        .header("Authorization", ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].shopOrderId").value(String.valueOf(pickupOverdue.shopId())))
                .andExpect(jsonPath("$.data.list[0].pickupOverdue").value(true));

        // 按订单号前缀筛选
        mvc.perform(get("/api/merchant/v1/orders")
                        .param("orderNo", expressPartial.shopNo().substring(0, 12))
                        .header("Authorization", ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.list[?(@.shopOrderId == '%s')]".formatted(expressPartial.shopId())).exists());

        // 快递单详情：含 shippedQty=1、remainingShipQty=2、包裹明细、收货地址、优惠摘要与操作日志
        mvc.perform(get("/api/merchant/v1/orders/{id}", expressPartial.shopId())
                        .header("Authorization", managerStore1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.statusEx").value("PARTIAL_SHIPPED"))
                .andExpect(jsonPath("$.data.items[0].shippedQty").value(1))
                .andExpect(jsonPath("$.data.items[0].remainingShipQty").value(2))
                .andExpect(jsonPath("$.data.shipments.length()").value(1))
                .andExpect(jsonPath("$.data.shipments[0].waybillNo").value("SF90001"))
                .andExpect(jsonPath("$.data.shippingAddress.name").value("收件人"))
                .andExpect(jsonPath("$.data.promotionSummary.fullReductionAmount").value(300))
                .andExpect(jsonPath("$.data.operateLogs.length()").value(1));

        // 自提单详情：含脱敏核销码，不透出明文 12 位码
        MvcResult pickupDetailRes = mvc.perform(get("/api/merchant/v1/orders/{id}", pickupOverdue.shopId())
                        .header("Authorization", managerStore1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.pickupCode.status").value("UNUSED"))
                .andExpect(jsonPath("$.data.pickupCode.maskedCode").value(
                        pickupCode.getCode().substring(0, 4) + "****" + pickupCode.getCode().substring(8)))
                .andReturn();
        assertThat(pickupDetailRes.getResponse().getContentAsString()).doesNotContain(pickupCode.getCode());

        // 跨门店详情被拒（403）；跨商户详情按不存在处理（163001）
        mvc.perform(get("/api/merchant/v1/orders/{id}", store2Order.shopId())
                        .header("Authorization", managerStore1))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/merchant/v1/orders/{id}", expressPartial.shopId())
                        .header("Authorization", ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(OrderErrorCode.ORDER_NOT_FOUND.code()));

        // 修改卖家备注：店员无 order:manage 权（403）；超长校验失败（100001）；店长成功并写日志
        mvc.perform(patch("/api/merchant/v1/orders/{id}/seller-remark", expressPartial.shopId())
                        .header("Authorization", clerkStore1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sellerRemark\":\"店员尝试备注\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/merchant/v1/orders/{id}/seller-remark", expressPartial.shopId())
                        .header("Authorization", managerStore1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sellerRemark\":\"" + "a".repeat(256) + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100001));
        mvc.perform(patch("/api/merchant/v1/orders/{id}/seller-remark", expressPartial.shopId())
                        .header("Authorization", managerStore1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sellerRemark\":\"VIP 优先发顺丰\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.sellerRemark").value("VIP 优先发顺丰"));

        // 详情里可以看到最新卖家备注与 SELLER_REMARK 日志
        mvc.perform(get("/api/merchant/v1/orders/{id}", expressPartial.shopId())
                        .header("Authorization", managerStore1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sellerRemark").value("VIP 优先发顺丰"))
                .andExpect(jsonPath("$.data.operateLogs[?(@.operateType == 'SELLER_REMARK')]").exists());
    }

    @Test
    void mallOrderCursorTabsDetailConfirmReceiveSoftDeleteAndIsolation() throws Exception {
        long merchantA = newMerchant();
        long merchantB = newMerchant();
        String shopCodeA = shopCode(merchantA);
        String shopCodeB = shopCode(merchantB);
        long store1 = newStore(merchantA, "静安门店");

        long customer1 = newCustomer(uniquePhone(), "顾客一");
        long customer2 = newCustomer(uniquePhone(), "顾客二");
        String token1 = "Bearer " + tokens.issue(LoginUser.customer(customer1));
        String token2 = "Bearer " + tokens.issue(LoginUser.customer(customer2));

        LocalDate tomorrow = LocalDate.now(clock).plusDays(1);
        OrderFixture unpaid = createOrder(merchantA, store1, null, customer1,
                OrderFulfillmentType.EXPRESS, OrderStatus.CREATED, 1, null, null, null, "13800001111", null);
        OrderFixture pendingShip = createOrder(merchantA, store1, null, customer1,
                OrderFulfillmentType.EXPRESS, OrderStatus.PAID, 2, null, null, null, "13800001111", null);
        OrderFixture shipped = createOrder(merchantA, store1, null, customer1,
                OrderFulfillmentType.EXPRESS, OrderStatus.SHIPPED, 1, null, null, null, "13800001111", null);
        MerchantContext.runAs(merchantA, () -> txTemplate.executeWithoutResult(st ->
                shipmentApi.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                        .shopOrderId(shipped.shopId())
                        .companyCode("SF")
                        .waybillNo("SF88801")
                        .shippedBy(1L)
                        .items(List.of(ShipmentItemCmd.builder().itemOrderId(shipped.itemId()).quantity(1).build()))
                        .build())));
        OrderFixture pendingPickup = createOrder(merchantA, store1, store1, customer1,
                OrderFulfillmentType.PICKUP, OrderStatus.PAID, 1,
                tomorrow, LocalTime.of(10, 0), LocalTime.of(11, 0), null, null);
        PickupCodeDTO pickupCode = MerchantContext.callAs(merchantA,
                () -> pickupCodeApi.createForOrder(pendingPickup.shopId(), store1));
        OrderFixture completed = createOrder(merchantA, store1, null, customer1,
                OrderFulfillmentType.EXPRESS, OrderStatus.COMPLETED, 1, null, null, null, "13800001111", null);
        OrderFixture canceled = createOrder(merchantA, store1, null, customer1,
                OrderFulfillmentType.EXPRESS, OrderStatus.CANCELED, 1, null, null, null, "13800001111", null);

        // 1. 游标分页遍历全部 6 单（pageSize=2）
        List<String> traversedIds = new ArrayList<>();
        String cursor = null;
        int guard = 0;
        do {
            var req = get("/api/mall/v1/{shopCode}/orders", shopCodeA)
                    .param("tab", "ALL")
                    .param("pageSize", "2")
                    .header("Authorization", token1);
            if (cursor != null) {
                req.param("cursor", cursor);
            }
            MvcResult res = mvc.perform(req).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0)).andReturn();
            JsonNode data = json.readTree(res.getResponse().getContentAsString()).path("data");
            for (JsonNode node : data.path("list")) {
                traversedIds.add(node.path("shopOrderId").asString());
            }
            boolean hasMore = data.path("hasMore").asBoolean();
            cursor = hasMore ? data.path("nextCursor").asString() : null;
            guard++;
        } while (cursor != null && guard < 10);

        assertThat(traversedIds).hasSize(6).doesNotHaveDuplicates();

        // 2. 各 Tab 精准过滤
        assertTabContainsOnly(shopCodeA, token1, "PENDING_PAY", unpaid.shopId());
        assertTabContainsOnly(shopCodeA, token1, "PENDING_SHIP", pendingShip.shopId());
        assertTabContainsOnly(shopCodeA, token1, "PENDING_RECEIVE", shipped.shopId());
        assertTabContainsOnly(shopCodeA, token1, "PENDING_PICKUP", pendingPickup.shopId());
        assertTabContainsOnly(shopCodeA, token1, "COMPLETED", completed.shopId());

        // 3. C 端自提详情含完整 12 位核销码与二维码载荷
        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{id}", shopCodeA, pendingPickup.shopId())
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.payOrderId").value(String.valueOf(pendingPickup.payId())))
                .andExpect(jsonPath("$.data.pickupCode.code").value(pickupCode.getCode()))
                .andExpect(jsonPath("$.data.pickupCode.qrPayload").value(pickupCode.getCode()))
                .andExpect(jsonPath("$.data.pickupLocationName").value("静安门店"));

        // 4. C 端快递详情含地址与包裹列表
        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{id}", shopCodeA, shipped.shopId())
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.shippingAddress.name").value("收件人"))
                .andExpect(jsonPath("$.data.shipments.length()").value(1))
                .andExpect(jsonPath("$.data.shipments[0].waybillNo").value("SF88801"));

        // 5. 他顾客与跨商户访问详情均返回 ORDER_NOT_FOUND
        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{id}", shopCodeA, shipped.shopId())
                        .header("Authorization", token2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(OrderErrorCode.ORDER_NOT_FOUND.code()));
        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{id}", shopCodeB, shipped.shopId())
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(OrderErrorCode.ORDER_NOT_FOUND.code()));

        // 6. 买家确认收货：非本人拒绝、非 SHIPPED 拒绝、本人成功 + 幂等重放
        mvc.perform(post("/api/mall/v1/{shopCode}/orders/{id}/confirm-receive", shopCodeA, shipped.shopId())
                        .header("Authorization", token2)
                        .header("Idempotency-Key", "f14-3-other-" + UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(OrderErrorCode.ORDER_NOT_FOUND.code()));
        mvc.perform(post("/api/mall/v1/{shopCode}/orders/{id}/confirm-receive", shopCodeA, pendingShip.shopId())
                        .header("Authorization", token1)
                        .header("Idempotency-Key", "f14-3-notship-" + UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(OrderErrorCode.ORDER_NOT_RECEIVABLE.code()));

        String idemKey = "f14-3-recv-" + UUID.randomUUID();
        mvc.perform(post("/api/mall/v1/{shopCode}/orders/{id}/confirm-receive", shopCodeA, shipped.shopId())
                        .header("Authorization", token1)
                        .header("Idempotency-Key", idemKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("RECEIVED"))
                .andExpect(jsonPath("$.data.receiveType").value("BUYER"))
                .andExpect(jsonPath("$.data.expiredAt").isNotEmpty());
        // 相同 Idempotency-Key 重放幂等返回成功
        mvc.perform(post("/api/mall/v1/{shopCode}/orders/{id}/confirm-receive", shopCodeA, shipped.shopId())
                        .header("Authorization", token1)
                        .header("Idempotency-Key", idemKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("RECEIVED"));

        // 校验 PAY 与 ITEM 同步推进为 RECEIVED
        Order payAfter = MerchantContext.callAs(merchantA, () -> orderMapper.selectPayOrderById(shipped.payId()));
        assertThat(payAfter.getStatus()).isEqualTo(OrderStatus.RECEIVED);

        // 7. 终态软删：非终态（PAID/RECEIVED）拒绝；终态（COMPLETED/CANCELED）成功、列表不可见、重复删除幂等
        mvc.perform(delete("/api/mall/v1/{shopCode}/orders/{id}", shopCodeA, pendingShip.shopId())
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(OrderErrorCode.ORDER_NOT_DELETABLE.code()));
        mvc.perform(delete("/api/mall/v1/{shopCode}/orders/{id}", shopCodeA, shipped.shopId())
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(OrderErrorCode.ORDER_NOT_DELETABLE.code()));
        mvc.perform(delete("/api/mall/v1/{shopCode}/orders/{id}", shopCodeA, completed.shopId())
                        .header("Authorization", token2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(OrderErrorCode.ORDER_NOT_FOUND.code()));

        mvc.perform(delete("/api/mall/v1/{shopCode}/orders/{id}", shopCodeA, completed.shopId())
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        // 重复软删幂等成功
        mvc.perform(delete("/api/mall/v1/{shopCode}/orders/{id}", shopCodeA, completed.shopId())
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        // 软删后详情不可见、列表不再包含
        mvc.perform(get("/api/mall/v1/{shopCode}/orders/{id}", shopCodeA, completed.shopId())
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(OrderErrorCode.ORDER_NOT_FOUND.code()));
        mvc.perform(get("/api/mall/v1/{shopCode}/orders", shopCodeA)
                        .param("tab", "ALL")
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list[?(@.shopOrderId == '%s')]".formatted(completed.shopId())).doesNotExist());

        // CANCELED 也可软删
        mvc.perform(delete("/api/mall/v1/{shopCode}/orders/{id}", shopCodeA, canceled.shopId())
                        .header("Authorization", token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    private void assertTabContainsOnly(String shopCode, String token, String tab, long expectedShopId) throws Exception {
        mvc.perform(get("/api/mall/v1/{shopCode}/orders", shopCode)
                        .param("tab", tab)
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.list.length()").value(1))
                .andExpect(jsonPath("$.data.list[0].shopOrderId").value(String.valueOf(expectedShopId)));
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

    private String uniquePhone() {
        long n = Math.abs(SEQ.incrementAndGet()) % 100_000_000L;
        return "139" + String.format("%08d", n);
    }

    private String maskPhone(String phone) {
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    private long newCustomer(String phone, String nickname) {
        long id = SEQ.incrementAndGet();
        jdbc.sql("""
                INSERT INTO auth_customer (id, phone, nickname, status, deleted, created_at, updated_at)
                VALUES (?, ?, ?, 'ACTIVE', 0, NOW(3), NOW(3))
                """).params(id, phone, nickname).update();
        return id;
    }

    private String staffToken(long merchantId, String role, long... storeIds) {
        long staffId = SEQ.incrementAndGet();
        boolean all = "OWNER".equals(role) || "ADMIN".equals(role);
        jdbc.sql("""
                INSERT INTO auth_staff_account (id, phone, password_hash, name, status, created_at, updated_at)
                VALUES (?, ?, NULL, ?, 'ACTIVE', NOW(3), NOW(3))
                """).params(staffId, "f14q-" + staffId, "测试员工" + staffId).update();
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

    private OrderFixture createOrder(
            long merchantId,
            long locationId,
            Long pickupLocationId,
            long customerId,
            OrderFulfillmentType fulfillmentType,
            OrderStatus status,
            int quantity,
            LocalDate pickupDate,
            LocalTime pickupSlotStart,
            LocalTime pickupSlotEnd,
            String shipToPhone,
            String promotionDetail) {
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
                    .title("测试商品")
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
            LocalDateTime payTime = status == OrderStatus.CREATED || status == OrderStatus.CANCELED ? null : now;
            LocalDateTime expiredAt = status == OrderStatus.CREATED ? now.plusMinutes(15) : null;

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
            pay.setStatus(status);
            pay.setPayTime(payTime);
            pay.setExpiredAt(expiredAt);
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
            shop.setPromotionAmount(promotionDetail == null ? 0L : 300L);
            shop.setPointsUsed(0);
            shop.setPointsAmount(0L);
            shop.setFreightAmount(0L);
            shop.setPayAmount(payAmount);
            shop.setPromotionDetail(promotionDetail);
            shop.setStatus(status);
            shop.setPayTime(payTime);
            shop.setExpiredAt(expiredAt);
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
            item.setStatus(status);
            item.setPayTime(payTime);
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

            return new OrderFixture(payId, payNo, shopId, shopNo, itemId);
        });
    }

    private record OrderFixture(long payId, String payNo, long shopId, String shopNo, long itemId) {
    }
}
