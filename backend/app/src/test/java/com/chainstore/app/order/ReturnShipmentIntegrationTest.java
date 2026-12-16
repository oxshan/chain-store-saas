package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.event.ShipmentCreatedEvent;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.ResultActions;

@Timeout(45)
class ReturnShipmentIntegrationTest extends IntegrationTest {

    private static final String PATH = "/api/mall/v1/{shopCode}/after-sales/{id}/return-shipment";
    private static final String BODY = "{\"companyCode\":\"SF\",\"waybillNo\":\"RETURN-001\"}";

    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;
    @Autowired OrderMapper orders;
    @Autowired ItemSnapshotMapper snapshots;
    @Autowired AfterSaleMapper sales;
    @Autowired AfterSaleItemMapper lines;
    @Autowired ShipmentApi shipments;

    private long merchant;
    private long customer;
    private long shop;
    private long item;
    private long sale;

    @BeforeEach
    void prepare() {
        merchant = ids.nextId();
        customer = ids.nextId();
        ensureMerchant(merchant);
        MerchantContext.runAs(merchant, () -> {
            Order pay = order(OrderLevel.PAY);
            assertThat(orders.insertPayOrder(pay)).isOne();
            Order parent = order(OrderLevel.SHOP);
            shop = parent.getId();
            parent.setParentOrderId(pay.getId());
            parent.setPayOrderId(pay.getId());
            assertThat(orders.insertShopOrder(parent)).isOne();
            ItemSnapshot snapshot = ItemSnapshot.builder().md5(UUID.randomUUID().toString().replace("-", ""))
                    .title("寄回商品").imageKey("item.png").specText("标准").specJson("{}").optionsJson("[]")
                    .originalPrice(50L).price(50L).sevenDayReturn(true).presaleLeadMinutes(0).detail("{}").build();
            assertThat(snapshots.insert(snapshot)).isOne();
            Order child = order(OrderLevel.ITEM);
            item = child.getId();
            child.setParentOrderId(shop);
            child.setPayOrderId(pay.getId());
            child.setSnapshotId(snapshot.getId());
            assertThat(orders.insertItemOrder(child)).isOne();
            AfterSale record = new AfterSale();
            sale = ids.nextId();
            record.setId(sale);
            record.setShopOrderId(shop);
            record.setLocationId(82L);
            record.setAfterSaleNo(numbers.next());
            record.setType(AfterSaleType.RETURN_REFUND);
            record.setStatus(AfterSaleStatus.PENDING_RETURN);
            record.setReason("退货");
            record.setRefundAmount(100L);
            record.setRefundPoints(0);
            record.setCreatedAt(LocalDateTime.now(clock));
            assertThat(sales.insertForShop(record, customer)).isOne();
            AfterSaleItem line = new AfterSaleItem();
            line.setId(ids.nextId());
            line.setAfterSaleId(sale);
            line.setItemOrderId(item);
            line.setQuantity(2);
            line.setRefundAmount(100L);
            line.setRefundPoints(0);
            line.setCreatedAt(record.getCreatedAt());
            assertThat(lines.insertForShop(line, shop, 82)).isOne();
        });
    }

    @Test
    void replaysHttpAndBusinessRequestsWithoutDuplicateDelivery() throws Exception {
        String key = UUID.randomUUID().toString();
        submit(merchant, customer, key, BODY).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.afterSaleId").value(Long.toString(sale)))
                .andExpect(jsonPath("$.data.status").value("PENDING_RECEIVE"))
                .andExpect(jsonPath("$.data.shipmentId").isString());
        String shipment = assertRegistered();
        submit(merchant, customer, key, BODY).andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.data.shipmentId").value(shipment));
        submit(BODY).andExpect(jsonPath("$.data.shipmentId").value(shipment));
        submit(BODY.replace("001", "002")).andExpect(jsonPath("$.code").value(163003));
        submit(BODY.replace("SF", "JD")).andExpect(jsonPath("$.code").value(163003));
        assertThat(assertRegistered()).isEqualTo(shipment);
    }

    @Test
    void requiresCustomerAndIdempotencyKey() throws Exception {
        mvc.perform(post(PATH, "t" + merchant, sale).contentType("application/json").content(BODY)
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(PATH, "t" + merchant, sale).contentType("application/json").content(BODY)
                        .header("Authorization", "Bearer " + tokens.issue(LoginUser.customer(customer))))
                .andExpect(jsonPath("$.code").value(100003));
        assertEmpty();
    }

    @Test
    void clientCannotOverrideApprovedQuantityOrRefundAmount() throws Exception {
        String forged = """
                {"companyCode":"SF","waybillNo":"RETURN-001","refundAmount":999999,
                 "items":[{"itemOrderId":"1","quantity":999}]}
                """;
        submit(forged).andExpect(jsonPath("$.code").value(0));
        assertRegistered();
        assertThat(jdbc.sql("SELECT refund_amount FROM ord_after_sale WHERE id = ?")
                .param(sale).query(Long.class).single()).isEqualTo(100L);
    }

    @Test
    void hidesForeignAndInvisibleOrders() throws Exception {
        long other = ids.nextId();
        ensureMerchant(other);
        submit(other, customer, "foreign-merchant", BODY).andExpect(jsonPath("$.code").value(163001));
        submit(merchant, ids.nextId(), "foreign-customer", BODY).andExpect(jsonPath("$.code").value(163001));
        jdbc.sql("UPDATE ord_order SET visible = 0 WHERE id = ?").param(shop).update();
        submit(BODY).andExpect(jsonPath("$.code").value(163001));
        assertEmpty();
    }

    @Test
    void rejectsWrongStateTypeLocationAndUnrelatedItem() throws Exception {
        jdbc.sql("UPDATE ord_after_sale SET status = 'PENDING_REVIEW' WHERE id = ?").param(sale).update();
        submit(BODY).andExpect(jsonPath("$.code").value(163003));
        jdbc.sql("UPDATE ord_after_sale SET type = 'REFUND_ONLY', status = 'PENDING_RETURN' WHERE id = ?")
                .param(sale).update();
        submit(BODY).andExpect(jsonPath("$.code").value(163003));
        jdbc.sql("UPDATE ord_after_sale SET type = 'RETURN_REFUND', location_id = 83 WHERE id = ?").param(sale).update();
        submit(BODY).andExpect(jsonPath("$.code").value(163001));
        jdbc.sql("UPDATE ord_after_sale SET location_id = 82 WHERE id = ?").param(sale).update();
        jdbc.sql("UPDATE ord_after_sale_item SET item_order_id = ? WHERE after_sale_id = ?").params(ids.nextId(), sale).update();
        submit(BODY).andExpect(jsonPath("$.code").value(163003));
        assertEmpty();
    }

    @Test
    void validatesInputAndRollsBackWhenFulfillmentFails() throws Exception {
        submit(BODY.replace("SF", " ")).andExpect(jsonPath("$.code").value(100001));
        submit(BODY.replace("RETURN-001", "x".repeat(65))).andExpect(jsonPath("$.code").value(100001));
        submit(BODY.replace("SF", "NONEXISTENT")).andExpect(jsonPath("$.code").value(172006));
        assertEmpty();
        submit(BODY).andExpect(jsonPath("$.code").value(0));
        assertRegistered();
    }

    @Test
    void concurrentRegistrationsShareOneShipmentAndSubscription() throws Exception {
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Void> register = () -> {
                barrier.await(5, TimeUnit.SECONDS);
                submit(BODY).andExpect(jsonPath("$.code").value(0));
                return null;
            };
            var first = pool.submit(register);
            var second = pool.submit(register);
            first.get(15, TimeUnit.SECONDS);
            second.get(15, TimeUnit.SECONDS);
            assertRegistered();
        } finally {
            pool.shutdownNow();
        }
    }

    private ResultActions submit(String body) throws Exception {
        return submit(merchant, customer, UUID.randomUUID().toString(), body);
    }

    private ResultActions submit(long tenant, long buyer, String key, String body) throws Exception {
        return mvc.perform(post(PATH, "t" + tenant, sale).contentType("application/json").content(body)
                        .header("Authorization", "Bearer " + tokens.issue(LoginUser.customer(buyer)))
                        .header("Idempotency-Key", key)).andExpect(status().isOk());
    }

    private String assertRegistered() {
        var saved = MerchantContext.callAs(merchant, () -> shipments.findReturnShipment(shop, sale)).orElseThrow();
        assertThat(saved.getShippedBy()).isEqualTo(customer);
        assertThat(saved.getWaybillNo()).isEqualTo("RETURN-001");
        assertThat(saved.getItems()).singleElement().satisfies(line -> {
            assertThat(line.getItemOrderId()).isEqualTo(item);
            assertThat(line.getQuantity()).isEqualTo(2);
        });
        assertThat(jdbc.sql("SELECT status FROM ord_after_sale WHERE id = ?").param(sale).query(String.class).single())
                .isEqualTo("PENDING_RECEIVE");
        assertCounts(1);
        return saved.getId().toString();
    }

    private void assertEmpty() {
        assertThat(jdbc.sql("""
                SELECT COUNT(*) FROM ord_after_sale WHERE id = ? AND status = 'PENDING_RETURN'
                  AND return_company_code IS NULL AND return_waybill_no IS NULL
                """).param(sale).query(Integer.class).single()).isOne();
        assertCounts(0);
    }

    private void assertCounts(int expected) {
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ful_shipment WHERE after_sale_id = ?")
                .param(sale).query(Integer.class).single()).isEqualTo(expected);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ?")
                .params(merchant, ShipmentCreatedEvent.TOPIC).query(Integer.class).single()).isEqualTo(expected);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order_operate_log WHERE order_id = ? AND operate_type = 'RETURN_SHIPMENT'")
                .param(shop).query(Integer.class).single()).isEqualTo(expected);
    }

    private Order order(OrderLevel level) {
        Order order = new Order();
        order.setId(ids.nextId());
        order.setOrderNo(numbers.next());
        order.setLevel(level);
        order.setCustomerId(customer);
        order.setMemberId(91L);
        order.setLocationId(82L);
        order.setFulfillmentType("EXPRESS");
        order.setQuantity(3);
        order.setGoodsAmount(150L);
        order.setPromotionAmount(0L);
        order.setPointsUsed(0);
        order.setPointsAmount(0L);
        order.setFreightAmount(0L);
        order.setPayAmount(150L);
        order.setStatus(OrderStatus.SHIPPED);
        order.setCreatedAt(LocalDateTime.now(clock));
        return order;
    }
}
