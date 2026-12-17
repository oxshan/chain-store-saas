package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.notification.event.SmsNotificationEvent;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.dto.CreateDeliveryShipmentCmd;
import com.chainstore.fulfillment.api.dto.ShipmentItemCmd;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.order.api.OrderErrorCode;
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
import com.chainstore.order.service.ExpressRefundService;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundCloseService;
import com.chainstore.order.service.RefundCouponService;
import com.chainstore.order.service.RefundNotificationService;
import com.chainstore.order.service.RefundPickupService;
import com.chainstore.order.service.RefundStockService;
import com.chainstore.order.service.RefundUsedPointsService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Timeout(45)
class RefundTransactionIntegrationTest extends IntegrationTest {

    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired MemberApi members;
    @Autowired PointsApi points;
    @Autowired StockApi stock;
    @Autowired PickupCodeApi codes;
    @Autowired ShipmentApi shipments;
    @Autowired ExpressRefundService express;
    @Autowired OrderMapper orders;
    @Autowired ItemSnapshotMapper snapshots;
    @Autowired AfterSaleMapper sales;
    @Autowired AfterSaleItemMapper lines;
    @Autowired OrderAfterSaleService afterSales;
    @Autowired RefundStockService inventory;
    @Autowired RefundUsedPointsService deductions;
    @Autowired RefundCouponService coupons;
    @Autowired RefundPickupService pickup;
    @Autowired RefundNotificationService notifications;
    @Autowired RefundCloseService closing;

    private long merchant;
    private long customer;
    private long member;
    private long warehouse;
    private long store;
    private long sku;
    private long coupon;
    private long pay;
    private long shop;
    private long item;
    private String phone;
    private String shopNo;
    private boolean selfPickup;

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void settlesEachShareOnceAndClosesOnlyAfterFinalRefund(boolean selfPickup) {
        create(selfPickup);
        MerchantContext.runAs(merchant, () -> {
            AfterSale first = request(0);
            assertThat(settle(first)).isOne();
            assertThat(settle(first)).isZero();
            assertState(1, "PARTIAL_REFUNDED");
            AfterSale second = request(0);
            assertThat(settle(second)).isOne();
            assertState(2, "PARTIAL_REFUNDED");
            AfterSale last = request(selfPickup ? 0 : 12);
            assertThat(settle(last)).isOne();
            assertState(3, "REFUNDED");
            var versions = orderVersions();
            for (AfterSale sale : List.of(first, second, last)) {
                assertThat(settle(sale)).isZero();
                assertPosting(sale, sale == last && !selfPickup ? "0.62" : "0.50");
            }
            assertThat(orderVersions()).isEqualTo(versions);
            assertState(3, "REFUNDED");
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rollsBackEveryFinalPostingAfterCloseAndRetriesOriginalSale(boolean selfPickup) {
        create(selfPickup);
        MerchantContext.runAs(merchant, () -> {
            AfterSale first = request(0);
            assertThat(settle(first)).isOne();
            AfterSale second = request(0);
            assertThat(settle(second)).isOne();
            AfterSale last = request(selfPickup ? 0 : 12);
            assertState(2, "IN_PROGRESS");
            var versions = orderVersions();
            var failure = new IllegalStateException("关闭后提交前失败");
            assertThatThrownBy(() -> transactions.executeWithoutResult(transaction -> {
                assertThat(settle(last)).isOne();
                assertState(3, "REFUNDED");
                assertPosting(last, selfPickup ? "0.50" : "0.62");
                throw failure;
            })).isSameAs(failure);
            assertThat(orderVersions()).isEqualTo(versions);
            assertState(2, "IN_PROGRESS");
            assertPosting(first, "0.50");
            assertPosting(second, "0.50");
            assertThat(sales.selectByShop(shop, warehouse, customer))
                    .filteredOn(sale -> sale.getId().equals(last.getId())).singleElement().satisfies(sale -> {
                        assertThat(sale.getStatus()).isEqualTo(AfterSaleStatus.REFUNDING);
                        assertThat(sale.getRefundedAt()).isNull();
                    });
            assertThat(settle(last)).isOne();
            assertPosting(last, selfPickup ? "0.50" : "0.62");
            assertState(3, "REFUNDED");
        });
    }

    @Test
    void expressRefundCompletesNetShipmentWithoutClosingOrderOrResendingPackage() {
        create(false);
        MerchantContext.runAs(merchant, () -> {
            transactions.executeWithoutResult(transaction -> shipments.createDeliveryShipment(
                    CreateDeliveryShipmentCmd.builder().shopOrderId(shop).companyCode("SF")
                            .waybillNo("SF" + shop).shippedBy(ids.nextId())
                            .items(List.of(new ShipmentItemCmd(item, 2))).build()));
            var shippedAt = shipments.listByShopOrderId(shop).getFirst().getShippedAt();
            AfterSale sale = request(0);
            assertThat(settle(sale)).isOne();
            assertThat(settle(sale)).isZero();
            assertState(1, "PARTIAL_REFUNDED", OrderStatus.SHIPPED);
            assertPosting(sale, "0.50");
            assertThat(orders.selectShopOrderByIdOnly(shop).getShipTime()).isEqualTo(shippedAt);
            assertThat(shipments.listByShopOrderId(shop)).hasSize(1);
            assertThat(shipments.sumShippedQtyByShopOrderId(shop)).containsExactlyEntriesOf(Map.of(item, 2));
        });
    }

    @Test
    void rejectsOtherMerchantWarehouseAndCustomerBeforePosting() {
        create(true);
        AfterSale sale = MerchantContext.callAs(merchant, () -> request(0));
        MerchantContext.runAs(ids.nextId(), () -> {
            assertThat(sales.selectByShop(shop, warehouse, customer)).isEmpty();
            assertThat(sales.markRefunded(sale.getId(), shop, warehouse, LocalDateTime.now(clock), null)).isZero();
            assertHidden(warehouse, customer);
        });
        MerchantContext.runAs(merchant, () -> {
            assertHidden(ids.nextId(), customer);
            assertHidden(warehouse, ids.nextId());
            assertState(0, "IN_PROGRESS");
            assertThat(settle(sale)).isOne();
            assertState(1, "PARTIAL_REFUNDED");
        });
    }

    private void assertHidden(long locationId, long customerId) {
        assertThatThrownBy(() -> transactions.executeWithoutResult(transaction ->
                afterSales.lockAndReview(shop, locationId, customerId)))
                .isInstanceOfSatisfying(BizException.class, error ->
                        assertThat(error.errorCode()).isEqualTo(OrderErrorCode.ORDER_NOT_FOUND));
    }

    @Test
    void concurrentFinalCallbacksCloseAndPostOnce() throws Exception {
        create(true);
        AfterSale last = MerchantContext.callAs(merchant, () -> {
            assertThat(settle(request(0))).isOne();
            assertThat(settle(request(0))).isOne();
            return request(0);
        });
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        Callable<Integer> callback = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return MerchantContext.callAs(merchant, () -> settle(last));
        };
        try {
            var left = pool.submit(callback);
            var right = pool.submit(callback);
            assertThat(List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(0, 1);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        MerchantContext.runAs(merchant, () -> {
            assertState(3, "REFUNDED");
            assertPosting(last, "0.50");
        });
    }

    private List<Integer> orderVersions() {
        return jdbc.sql("SELECT version FROM ord_order WHERE merchant_id = ? ORDER BY id")
                .param(merchant).query(Integer.class).list();
    }

    private int settle(AfterSale sale) {
        return transactions.execute(transaction -> {
            var parent = orders.selectShopOrderByIdForUpdate(shop);
            if (parent.getStatus() != OrderStatus.CLOSED) {
                afterSales.lockAndReview(shop, warehouse, customer);
            }
            long saleId = sale.getId();
            int changed = sales.markRefunded(saleId, shop, warehouse, LocalDateTime.now(clock), null);
            if (parent.getStatus() != OrderStatus.CLOSED) {
                afterSales.synchronize(shop, warehouse, customer);
                inventory.restore(shop, warehouse, customer, saleId);
                deductions.restore(shop, warehouse, customer, saleId);
                coupons.returnIfFullyRefunded(shop, warehouse, customer, saleId);
                if (selfPickup) {
                    pickup.releaseIfFullyRefunded(shop, warehouse, customer, saleId);
                } else {
                    express.reconcileAfterRefund(shop, warehouse, customer);
                }
                notifications.publishSucceeded(shop, warehouse, customer, saleId);
            }
            closing.closeIfFullyRefunded(shop, warehouse, customer, saleId);
            return changed;
        });
    }

    private void assertPosting(AfterSale sale, String amount) {
        assertThat(sales.selectByShop(shop, warehouse, customer))
                .filteredOn(row -> row.getId().equals(sale.getId())).singleElement().satisfies(row -> {
                    assertThat(row.getStatus()).isEqualTo(AfterSaleStatus.REFUNDED);
                    assertThat(row.getRefundedAt()).isNotNull();
                });
        assertThat(jdbc.sql("""
                SELECT change_qty FROM inv_stock_ledger WHERE merchant_id = ? AND location_id = ?
                AND sku_id = ? AND biz_type = 'REFUND_RETURN' AND biz_no = ?
                """).params(merchant, warehouse, sku, sale.getAfterSaleNo()).query(Integer.class).single()).isOne();
        assertThat(jdbc.sql("""
                SELECT change_points FROM mbr_points_ledger WHERE member_id = ? AND biz_type = 'USE_RETURN'
                AND biz_no = ?
                """).params(member, "AFTER_SALE:" + sale.getId()).query(Integer.class).single()).isEqualTo(3);
        String key = "refund-succeeded:" + merchant + ":" + sale.getId();
        String payload = jdbc.sql("""
                SELECT payload FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ? AND msg_key = ?
                """).params(merchant, SmsNotificationEvent.TOPIC, key).query(String.class).single();
        var event = json.readValue(payload, SmsNotificationEvent.class);
        assertThat(event.getEventId()).isEqualTo(key);
        assertThat(event.getReceiverPhone()).isEqualTo(phone);
        assertThat(event.getTemplateCode()).isEqualTo("REFUND_SUCCEEDED");
        assertThat(event.getParams()).isEqualTo(Map.of("amount", amount));
    }

    private void assertState(int count, String reverse) {
        assertState(count, reverse, count == 3 ? OrderStatus.CLOSED : OrderStatus.PAID);
    }

    private void assertState(int count, String reverse, OrderStatus status) {
        boolean closed = status == OrderStatus.CLOSED;
        var child = orders.selectItemOrderById(item, warehouse);
        var parent = orders.selectShopOrderByIdOnly(shop);
        assertThat(child.getRefundedQuantity()).isEqualTo(count);
        assertThat(child.getRefundedAmount()).isEqualTo(50L * count);
        assertThat(child.getReverseStatus()).isEqualTo(reverse);
        assertThat(parent.getReverseStatus()).isEqualTo(reverse);
        assertThat(List.of(orders.selectPayOrderById(pay), parent, child)).allSatisfy(order -> {
            assertThat(order.getStatus()).isEqualTo(status);
            assertThat(order.getCancelReason()).isEqualTo(closed ? "REFUNDED" : null);
        });
        assertThat(jdbc.sql("""
                SELECT order_id FROM ord_order_operate_log WHERE merchant_id = ? AND operate_type = 'CLOSE'
                """).param(merchant).query(Long.class).list())
                .containsExactlyInAnyOrderElementsOf(closed ? List.of(pay, shop, item) : List.of());
        assertThat(stock.available(warehouse, List.of(sku))).containsEntry(sku, 7 + count);
        assertThat(jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?")
                .param(member).query(Integer.class).single()).isEqualTo(3 * count);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM inv_stock_ledger WHERE merchant_id = ? AND biz_type = 'REFUND_RETURN'")
                .param(merchant).query(Integer.class).single()).isEqualTo(count);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE member_id = ? AND biz_type = 'USE_RETURN'")
                .param(member).query(Integer.class).single()).isEqualTo(count);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ?")
                .params(merchant, SmsNotificationEvent.TOPIC).query(Integer.class).single()).isEqualTo(count);
        var voucher = jdbc.sql("SELECT status, shop_order_id FROM mkt_member_coupon WHERE id = ?")
                .param(coupon).query().singleRow();
        assertThat(voucher.get("status")).isEqualTo(closed ? "UNUSED" : "USED");
        assertThat(voucher.get("shop_order_id")).isEqualTo(closed ? null : shop);
        var reservations = jdbc.sql("SELECT status FROM store_pickup_slot_reservation WHERE merchant_id = ?")
                .param(merchant).query(String.class).list();
        if (selfPickup) {
            assertThat(codes.findByShopOrderId(shop).orElseThrow().getStatus())
                    .isEqualTo(closed ? PickupCodeStatus.VOID : PickupCodeStatus.UNUSED);
            assertThat(reservations).containsExactly(closed ? "RELEASED" : "RESERVED");
            assertThat(jdbc.sql("SELECT booked FROM store_pickup_slot_booking WHERE merchant_id = ?")
                    .param(merchant).query(Integer.class).single()).isEqualTo(closed ? 1 : 2);
        } else {
            assertThat(codes.findByShopOrderId(shop)).isEmpty();
            assertThat(reservations).isEmpty();
        }
    }

    private AfterSale request(long freight) {
        return transactions.execute(transaction -> {
            afterSales.lockAndReview(shop, warehouse, customer);
            var sale = new AfterSale();
            sale.setId(ids.nextId());
            sale.setAfterSaleNo(numbers.next());
            sale.setShopOrderId(shop);
            sale.setLocationId(warehouse);
            sale.setType(AfterSaleType.REFUND_ONLY);
            sale.setStatus(AfterSaleStatus.REFUNDING);
            sale.setReason("未履约");
            sale.setRefundAmount(50L + freight);
            sale.setRefundPoints(3);
            sale.setCreatedAt(LocalDateTime.now(clock));
            assertThat(sales.insertForShop(sale, customer)).isOne();
            var line = new AfterSaleItem();
            line.setId(ids.nextId());
            line.setAfterSaleId(sale.getId());
            line.setItemOrderId(item);
            line.setQuantity(1);
            line.setRefundAmount(50L);
            line.setRefundPoints(3);
            line.setCreatedAt(sale.getCreatedAt());
            assertThat(lines.insertForShop(line, shop, warehouse)).isOne();
            afterSales.synchronize(shop, warehouse, customer);
            return sale;
        });
    }

    private void create(boolean pickupOrder) {
        selfPickup = pickupOrder;
        merchant = ids.nextId();
        customer = ids.nextId();
        warehouse = ids.nextId();
        store = ids.nextId();
        sku = ids.nextId();
        coupon = ids.nextId();
        phone = "139" + String.format("%08d", customer % 100_000_000);
        MerchantContext.runAs(merchant, () -> transactions.executeWithoutResult(transaction -> {
            ensureMerchant(merchant);
            jdbc.sql("""
                    INSERT INTO auth_customer (id, phone, nickname, status, deleted, created_at, updated_at)
                    VALUES (?, ?, '退款测试', 'ACTIVE', 0, NOW(3), NOW(3))
                    """).params(customer, phone).update();
            member = members.ensureMember(customer);
            Order payment = order(OrderLevel.PAY);
            pay = payment.getId();
            assertThat(orders.insertPayOrder(payment)).isOne();
            Order parent = order(OrderLevel.SHOP);
            shop = parent.getId();
            shopNo = parent.getOrderNo();
            parent.setParentOrderId(pay);
            parent.setPayOrderId(pay);
            parent.setPromotionDetail("{\"memberCouponId\":\"" + coupon + "\",\"couponAmount\":21}");
            if (selfPickup) {
                parent.setPickupLocationId(store);
            }
            assertThat(orders.insertShopOrder(parent)).isOne();
            var snapshot = ItemSnapshot.builder().md5(UUID.randomUUID().toString().replace("-", ""))
                    .title("商品").imageKey("item.png").specText("标准").specJson("{}").optionsJson("[]")
                    .originalPrice(60L).price(60L).sevenDayReturn(true).presaleLeadMinutes(0).detail("{}").build();
            assertThat(snapshots.insert(snapshot)).isOne();
            Order child = order(OrderLevel.ITEM);
            item = child.getId();
            child.setParentOrderId(shop);
            child.setPayOrderId(pay);
            child.setSnapshotId(snapshot.getId());
            child.setSkuId(sku);
            child.setHqSkuId(ids.nextId());
            assertThat(orders.insertItemOrder(child)).isOne();
            jdbc.sql("""
                    INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                    VALUES (?, ?, ?, ?, 10, NOW(3), NOW(3))
                    """).params(ids.nextId(), merchant, warehouse, sku).update();
            stock.deduct(warehouse, List.of(new StockLine(sku, 3)), shopNo);
            jdbc.sql("UPDATE mbr_member SET points_balance = 9 WHERE id = ?").param(member).update();
            points.use(member, 9, shopNo);
            LocalDateTime now = LocalDateTime.now(clock);
            jdbc.sql("""
                    INSERT INTO mkt_member_coupon (id, merchant_id, template_id, customer_id, member_id, status,
                        valid_start, valid_end, shop_order_id, used_at, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, 'USED', ?, ?, ?, ?, NOW(3), NOW(3))
                    """).params(coupon, merchant, ids.nextId(), customer, member, now.minusDays(1),
                    now.plusDays(1), shop, now).update();
            if (selfPickup) {
                codes.createForOrder(shop, store);
                jdbc.sql("""
                        INSERT INTO store_pickup_slot_booking (id, merchant_id, location_id, slot_date, slot_start,
                            capacity, booked, created_at, updated_at)
                        VALUES (?, ?, ?, ?, '09:00', 3, 2, NOW(3), NOW(3))
                        """).params(ids.nextId(), merchant, store, now.toLocalDate()).update();
                jdbc.sql("""
                        INSERT INTO store_pickup_slot_reservation (id, merchant_id, location_id, slot_date, slot_start,
                            biz_no, status, created_at, updated_at)
                        VALUES (?, ?, ?, ?, '09:00', ?, 'RESERVED', NOW(3), NOW(3))
                        """).params(ids.nextId(), merchant, store, now.toLocalDate(), shopNo).update();
            }
        }));
    }

    private Order order(OrderLevel level) {
        long freight = selfPickup || level == OrderLevel.ITEM ? 0 : 12;
        var order = new Order();
        order.setId(ids.nextId());
        order.setOrderNo(numbers.next());
        order.setLevel(level);
        order.setCustomerId(customer);
        order.setMemberId(member);
        order.setLocationId(warehouse);
        order.setFulfillmentType(selfPickup ? "PICKUP" : "EXPRESS");
        order.setQuantity(3);
        order.setGoodsAmount(180L);
        order.setPromotionAmount(21L);
        order.setPointsUsed(9);
        order.setPointsAmount(9L);
        order.setFreightAmount(freight);
        order.setPayAmount(150L + freight);
        order.setStatus(OrderStatus.PAID);
        order.setCreatedAt(LocalDateTime.now(clock));
        return order;
    }

    @AfterEach
    void cleanUp() {
        transactions.executeWithoutResult(transaction -> {
            for (String table : List.of("sys_mq_outbox", "ord_order_operate_log", "ord_after_sale_item",
                    "ord_after_sale", "ful_shipment_item", "ful_shipment", "ful_pickup_code",
                    "store_pickup_slot_reservation", "store_pickup_slot_booking",
                    "inv_stock_ledger", "inv_sku_stock", "mbr_points_ledger", "mkt_member_coupon", "mbr_member",
                    "ord_order", "ord_item_snapshot")) {
                jdbc.sql("DELETE FROM " + table + " WHERE merchant_id = ?").param(merchant).update();
            }
            jdbc.sql("DELETE FROM auth_customer WHERE id = ?").param(customer).update();
            jdbc.sql("DELETE FROM plat_merchant WHERE id = ?").param(merchant).update();
        });
    }
}
