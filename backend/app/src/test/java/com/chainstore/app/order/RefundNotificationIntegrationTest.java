package com.chainstore.app.order;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.notification.event.SmsNotificationEvent;
import com.chainstore.common.tenant.MerchantContext;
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
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundNotificationService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Timeout(45)
class RefundNotificationIntegrationTest extends IntegrationTest {

    private static final long LOCATION = 82;
    private static final AtomicInteger PHONE_SEQUENCE = new AtomicInteger(8100);

    @Autowired RefundNotificationService notifications;
    @Autowired OrderAfterSaleService afterSales;
    @Autowired OrderMapper orders;
    @Autowired AfterSaleMapper sales;
    @Autowired AfterSaleItemMapper lines;
    @Autowired ItemSnapshotMapper snapshots;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;

    private long merchant;
    private long customer;
    private String phone;
    private long shop;
    private long item;

    @BeforeEach
    void prepare() {
        merchant = ids.nextId();
        customer = ids.nextId();
        phone = "1380015" + PHONE_SEQUENCE.incrementAndGet();
        jdbc.sql("""
                INSERT INTO auth_customer (id, phone, nickname, status, deleted, created_at, updated_at)
                VALUES (?, ?, '测试顾客', 'ACTIVE', 0, NOW(3), NOW(3))
                """).params(customer, phone).update();
        MerchantContext.runAs(merchant, this::createOrder);
    }

    @Test
    void separateEventsUseEachApplicationsCashIncludingFreight() {
        MerchantContext.runAs(merchant, () -> {
            long first = request(1, 50, 0);
            success(first);
            long last = request(1, 50, 5);
            success(last);
            success(first);
            assertEvent(first, "0.50");
            assertEvent(last, "0.55");
            assertThat(count()).isEqualTo(2);
        });
    }

    @Test
    void zeroCashApplicationDoesNotClaimChannelRefund() {
        MerchantContext.runAs(merchant, () -> {
            assertThat(success(request(1, 0, 0))).isOne();
            assertThat(count()).isZero();
            long last = request(1, 100, 5);
            assertThat(success(last)).isOne();
            assertEvent(last, "1.05");
            assertThat(count()).isOne();
        });
    }

    @Test
    void rollbackDiscardsSuccessAndEventThenRetryCommitsBoth() {
        MerchantContext.runAs(merchant, () -> {
            long sale = request(2, 100, 5);
            transactions.executeWithoutResult(tx -> {
                success(sale);
                assertEvent(sale, "1.05");
                tx.setRollbackOnly();
            });
            assertThat(count()).isZero();
            assertThat(success(sale)).isOne();
            assertEvent(sale, "1.05");
        });
    }

    @Test
    void missingCustomerNeverFallsBackToDeliveryPhone() {
        jdbc.sql("UPDATE auth_customer SET deleted = 1 WHERE id = ?").param(customer).update();
        MerchantContext.runAs(merchant, () -> assertThat(success(request(2, 100, 5))).isOne());
        assertThat(count()).isZero();
    }

    @Test
    void requiresTransactionAndSynchronizedSuccess() {
        MerchantContext.runAs(merchant, () -> {
            long sale = request(2, 100, 5);
            assertThatThrownBy(() -> notifications.publishSucceeded(shop, LOCATION, customer, sale))
                    .isInstanceOf(IllegalTransactionStateException.class);
            for (boolean mark : new boolean[]{false, true}) {
                assertThatThrownBy(() -> transactions.executeWithoutResult(tx -> {
                    if (mark) {
                        assertThat(markRefunded(sale)).isOne();
                    }
                    notifications.publishSucceeded(shop, LOCATION, customer, sale);
                })).isInstanceOfSatisfying(BizException.class,
                        failure -> assertThat(failure.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
            }
            assertThat(count()).isZero();
        });
    }

    @Test
    void hidesForeignTenantLocationCustomerAndUnrelatedApplication() {
        MerchantContext.runAs(merchant, () -> {
            long sale = request(2, 100, 5);
            transactions.executeWithoutResult(tx -> {
                assertThat(markRefunded(sale)).isOne();
                afterSales.synchronize(shop, LOCATION, customer);
            });
            MerchantContext.runAs(ids.nextId(), () -> hidden(LOCATION, customer, sale));
            hidden(LOCATION + 1, customer, sale);
            hidden(LOCATION, customer + 1, sale);
            createOrder();
            hidden(LOCATION, customer, sale);
            assertThat(count()).isZero();
        });
    }

    @Test
    void concurrentCallbacksRegisterOnlyOnce() throws Exception {
        long sale = MerchantContext.callAs(merchant, () -> request(2, 100, 5));
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        Callable<Integer> callback = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return MerchantContext.callAs(merchant, () -> success(sale));
        };
        try {
            var first = pool.submit(callback);
            var second = pool.submit(callback);
            assertThat(first.get(15, TimeUnit.SECONDS) + second.get(15, TimeUnit.SECONDS)).isOne();
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(count()).isOne();
        assertEvent(sale, "1.05");
    }

    private void hidden(long locationId, long customerId, long sale) {
        assertThatThrownBy(() -> transactions.executeWithoutResult(tx ->
                notifications.publishSucceeded(shop, locationId, customerId, sale)))
                .isInstanceOfSatisfying(BizException.class,
                        failure -> assertThat(failure.errorCode()).isEqualTo(ORDER_NOT_FOUND));
    }

    private int count() {
        return jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ?")
                .params(merchant, SmsNotificationEvent.TOPIC).query(Integer.class).single();
    }

    private void assertEvent(long sale, String amount) {
        String key = "refund-succeeded:" + merchant + ":" + sale;
        String payload = jdbc.sql("""
                SELECT payload FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ? AND msg_key = ?
                """).params(merchant, SmsNotificationEvent.TOPIC, key).query(String.class).single();
        var event = json.readValue(payload, SmsNotificationEvent.class);
        assertThat(event.getEventId()).isEqualTo(key);
        assertThat(event.getMerchantId()).isEqualTo(merchant);
        assertThat(event.getReceiverPhone()).isEqualTo(phone);
        assertThat(event.getTemplateCode()).isEqualTo("REFUND_SUCCEEDED");
        assertThat(event.getParams()).isEqualTo(Map.of("amount", amount));
    }

    private int success(long sale) {
        return transactions.execute(tx -> {
            int changed = markRefunded(sale);
            afterSales.synchronize(shop, LOCATION, customer);
            notifications.publishSucceeded(shop, LOCATION, customer, sale);
            return changed;
        });
    }

    private int markRefunded(long sale) {
        afterSales.lockAndReview(shop, LOCATION, customer);
        return sales.markRefunded(sale, shop, LOCATION, LocalDateTime.now(clock), null);
    }

    private long request(int quantity, long cash, long freight) {
        return transactions.execute(tx -> {
            afterSales.lockAndReview(shop, LOCATION, customer);
            var sale = new AfterSale();
            sale.setId(ids.nextId());
            sale.setAfterSaleNo(numbers.next());
            sale.setShopOrderId(shop);
            sale.setLocationId(LOCATION);
            sale.setType(AfterSaleType.REFUND_ONLY);
            sale.setStatus(AfterSaleStatus.REFUNDING);
            sale.setReason("未发货");
            sale.setRefundAmount(cash + freight);
            sale.setRefundPoints(0);
            sale.setCreatedAt(LocalDateTime.now(clock));
            assertThat(sales.insertForShop(sale, customer)).isOne();
            var line = new AfterSaleItem();
            line.setId(ids.nextId());
            line.setAfterSaleId(sale.getId());
            line.setItemOrderId(item);
            line.setQuantity(quantity);
            line.setRefundAmount(cash);
            line.setRefundPoints(0);
            line.setCreatedAt(sale.getCreatedAt());
            assertThat(lines.insertForShop(line, shop, LOCATION)).isOne();
            afterSales.synchronize(shop, LOCATION, customer);
            return sale.getId();
        });
    }

    private void createOrder() {
        Order pay = order(OrderLevel.PAY, 5);
        assertThat(orders.insertPayOrder(pay)).isOne();
        Order parent = order(OrderLevel.SHOP, 5);
        shop = parent.getId();
        parent.setPayOrderId(pay.getId());
        parent.setParentOrderId(pay.getId());
        assertThat(orders.insertShopOrder(parent)).isOne();
        jdbc.sql("""
                INSERT INTO ord_order_address (id, merchant_id, order_id, address_type, name, phone, province_code,
                    city_code, province, city, detail, created_at, updated_at)
                VALUES (?, ?, ?, 'SHIP_TO', '收件人', '13900000000', '11', '1101', '省', '市', '地址', NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, shop).update();
        var snapshot = ItemSnapshot.builder().md5(UUID.randomUUID().toString().replace("-", ""))
                .title("商品").imageKey("item.png").specText("标准").specJson("{}").optionsJson("[]")
                .originalPrice(50L).price(50L).sevenDayReturn(true).presaleLeadMinutes(0).detail("{}").build();
        assertThat(snapshots.insert(snapshot)).isOne();
        Order child = order(OrderLevel.ITEM, 0);
        item = child.getId();
        child.setParentOrderId(shop);
        child.setPayOrderId(pay.getId());
        child.setSkuId(91L);
        child.setHqSkuId(99L);
        child.setSnapshotId(snapshot.getId());
        assertThat(orders.insertItemOrder(child)).isOne();
    }

    private Order order(OrderLevel level, long freight) {
        var order = new Order();
        order.setId(ids.nextId());
        order.setOrderNo(numbers.next());
        order.setLevel(level);
        order.setCustomerId(customer);
        order.setMemberId(90L);
        order.setLocationId(LOCATION);
        order.setFulfillmentType("EXPRESS");
        order.setQuantity(2);
        order.setGoodsAmount(100L);
        order.setPromotionAmount(0L);
        order.setPointsUsed(0);
        order.setPointsAmount(0L);
        order.setFreightAmount(freight);
        order.setPayAmount(100 + freight);
        order.setStatus(OrderStatus.PAID);
        order.setCreatedAt(LocalDateTime.now(clock));
        return order;
    }
}
