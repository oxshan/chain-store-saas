package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.notification.event.SmsNotificationEvent;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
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
import com.chainstore.order.bo.AfterSaleApplicationBO;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.dto.ReturnShipmentReqDTO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.AfterSaleApplyService;
import com.chainstore.order.service.AfterSaleReceiptService;
import com.chainstore.order.service.ReturnShipmentService;
import com.chainstore.order.service.ZeroRefundSettlementService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(45)
class ZeroRefundSettlementIntegrationTest extends IntegrationTest {

    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;
    @Autowired MemberApi members;
    @Autowired PointsApi points;
    @Autowired StockApi stock;
    @Autowired PickupCodeApi codes;
    @Autowired ShipmentApi shipments;
    @Autowired OrderMapper orders;
    @Autowired ItemSnapshotMapper snapshots;

    @Autowired PlatformTransactionManager manager;
    @Autowired AfterSaleApplyService applications;
    @Autowired AfterSaleReceiptService receipts;
    @Autowired ReturnShipmentService returns;
    @Autowired ZeroRefundSettlementService settlement;

    private TransactionTemplate transactions;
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

    @BeforeEach
    void setup() {
        transactions = new TransactionTemplate(manager);
        transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transactions.setTimeout(12);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void settlesCumulativeSharesAndReplaysBeforeAndAfterClose(boolean pickup) {
        create(pickup);
        MerchantContext.runAs(merchant, () -> {
            AfterSaleApplicationBO first = transactions.execute(tx -> {
                var intent = apply(AfterSaleType.REFUND_ONLY);
                assertThat(settlement.settleApplication(shop, warehouse, customer, intent)).isTrue();
                return intent;
            });
            assertThat(settle(first)).isFalse();
            assertState(1, "PARTIAL_REFUNDED", OrderStatus.PAID);
            assertThat(settle(request())).isTrue();
            assertState(2, "PARTIAL_REFUNDED", OrderStatus.PAID);
            var last = request();
            assertThat(last.getRefundPoints()).isEqualTo(4);
            assertThat(settle(last)).isTrue();
            var versions = orderVersions();
            assertThat(settle(first)).isFalse();
            assertThat(settle(last)).isFalse();
            assertThat(orderVersions()).isEqualTo(versions);
            assertState(3, "REFUNDED", OrderStatus.CLOSED);
        });
    }

    @Test
    void requiresCallerReadCommittedWriteTransaction() {
        create(false);
        MerchantContext.runAs(merchant, () -> {
            var intent = request();
            assertThatThrownBy(() -> settlement.settleApplication(shop, warehouse, customer, intent))
                    .isInstanceOf(IllegalTransactionStateException.class);
            var invalid = new TransactionTemplate(manager);
            invalid.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            assertThatThrownBy(() -> invalid.executeWithoutResult(tx ->
                    settlement.settleApplication(shop, warehouse, customer, intent))).isInstanceOf(BizException.class);
            invalid.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            invalid.setReadOnly(true);
            assertThatThrownBy(() -> invalid.executeWithoutResult(tx ->
                    settlement.settleApplication(shop, warehouse, customer, intent))).isInstanceOf(BizException.class);
            assertState(0, "IN_PROGRESS", OrderStatus.PAID);
        });
    }

    @Test
    void failedCouponReturnRollsBackStockAndPointsBeforeRetry() {
        create(true);
        MerchantContext.runAs(merchant, () -> {
            assertThat(settle(request())).isTrue();
            assertThat(settle(request())).isTrue();
            var last = request();
            jdbc.sql("UPDATE mkt_member_coupon SET shop_order_id = ? WHERE id = ?")
                    .params(ids.nextId(), coupon).update();
            assertThatThrownBy(() -> settle(last)).isInstanceOf(BizException.class);
            jdbc.sql("UPDATE mkt_member_coupon SET shop_order_id = ? WHERE id = ?").params(shop, coupon).update();
            assertState(2, "IN_PROGRESS", OrderStatus.PAID);
            assertThat(settle(last)).isTrue();
            assertState(3, "REFUNDED", OrderStatus.CLOSED);
        });
    }

    @Test
    void rollsBackFinalPostingAndRetriesSameIntent() {
        create(true);
        MerchantContext.runAs(merchant, () -> {
            assertThat(settle(request())).isTrue();
            assertThat(settle(request())).isTrue();
            var last = request();
            var versions = orderVersions();
            assertThatThrownBy(() -> transactions.executeWithoutResult(tx -> {
                assertThat(settlement.settleApplication(shop, warehouse, customer, last)).isTrue();
                assertState(3, "REFUNDED", OrderStatus.CLOSED);
                throw new IllegalStateException("外层回滚");
            })).isInstanceOf(IllegalStateException.class).hasMessage("外层回滚");
            assertThat(orderVersions()).isEqualTo(versions);
            assertState(2, "IN_PROGRESS", OrderStatus.PAID);
            assertThat(settle(last)).isTrue();
            assertState(3, "REFUNDED", OrderStatus.CLOSED);
        });
    }

    @Test
    void rejectsOtherTenantLocationCustomerAndMismatchedIntent() {
        create(false);
        var intent = MerchantContext.callAs(merchant, this::request);
        MerchantContext.runAs(ids.nextId(), () -> assertHidden(warehouse, customer, intent));
        MerchantContext.runAs(merchant, () -> {
            assertHidden(store, customer, intent);
            assertHidden(warehouse, ids.nextId(), intent);
            var wrong = new AfterSaleApplicationBO(intent.getAfterSaleId(), intent.getAfterSaleNo(), pay,
                    AfterSaleStatus.REFUNDING, 0L, 4, true);
            assertThatThrownBy(() -> settle(wrong)).isInstanceOf(BizException.class);
            jdbc.sql("UPDATE ord_after_sale SET refund_points = 4 WHERE id = ?").param(intent.getAfterSaleId()).update();
            jdbc.sql("UPDATE ord_after_sale_item SET refund_points = 4 WHERE after_sale_id = ?")
                    .param(intent.getAfterSaleId()).update();
            assertThatThrownBy(() -> settle(wrong)).isInstanceOf(BizException.class);
            assertState(0, "IN_PROGRESS", OrderStatus.PAID);
        });
    }

    private void assertHidden(long location, long buyer, AfterSaleApplicationBO intent) {
        assertThatThrownBy(() -> transactions.executeWithoutResult(tx ->
                settlement.settleApplication(shop, location, buyer, intent)))
                .isInstanceOfSatisfying(BizException.class, error ->
                        assertThat(error.errorCode()).isEqualTo(OrderErrorCode.ORDER_NOT_FOUND));
    }

    @Test
    void zeroCashShareOfPositiveOrderStillNeedsEarnedPointsReview() {
        create(false);
        MerchantContext.runAs(merchant, () -> {
            jdbc.sql("UPDATE ord_order SET freight_amount = 5, pay_amount = 5 WHERE id IN (?, ?)").params(shop, pay).update();
            var intent = request();
            assertThat(intent.getRefundAmount()).isZero();
            assertThatThrownBy(() -> settle(intent)).isInstanceOfSatisfying(BizException.class, error ->
                    assertThat(error.errorCode()).isEqualTo(OrderErrorCode.ORDER_STATUS_CONFLICT));
            assertState(0, "IN_PROGRESS", OrderStatus.PAID);
        });
    }

    @Test
    void netShipmentAndReceiptUseTheSameSettlement() {
        create(false);
        MerchantContext.runAs(merchant, () -> {
            transactions.executeWithoutResult(tx -> shipments.createDeliveryShipment(
                    CreateDeliveryShipmentCmd.builder().shopOrderId(shop).companyCode("SF")
                            .waybillNo("SF" + shop).shippedBy(ids.nextId())
                            .items(List.of(new ShipmentItemCmd(item, 2))).build()));
            assertThat(settle(request())).isTrue();
            assertState(1, "PARTIAL_REFUNDED", OrderStatus.SHIPPED);
            var application = transactions.execute(tx -> apply(AfterSaleType.RETURN_REFUND));
            assertThatThrownBy(() -> settle(application)).isInstanceOf(BizException.class);
            long sale = application.getAfterSaleId();
            jdbc.sql("""
                    UPDATE ord_after_sale SET status = 'PENDING_RETURN', reviewed_by = 71, reviewed_at = NOW(3)
                    WHERE id = ? AND status = 'PENDING_REVIEW'
                    """).param(sale).update();
            var request = new ReturnShipmentReqDTO();
            request.setCompanyCode("SF");
            request.setWaybillNo("SF" + sale);
            returns.register(shopCode(merchant), customer, sale, request);
            StaffContext.set(new StaffAccess(ids.nextId(), ids.nextId(), "STORE_MANAGER", false,
                    Set.of(warehouse), Set.of("after-sale:manage")));
            try {
                var intent = transactions.execute(tx -> {
                    var receipt = receipts.confirmReceipt(sale);
                    assertThat(settlement.settleReceipt(shop, warehouse, customer, receipt)).isTrue();
                    return receipt;
                });
                transactions.executeWithoutResult(tx ->
                        assertThat(settlement.settleReceipt(shop, warehouse, customer, intent)).isFalse());
            } finally {
                StaffContext.clear();
            }
            assertState(2, "PARTIAL_REFUNDED", OrderStatus.SHIPPED);
        });
    }

    @Test
    void concurrentFinalCallbacksCloseAndPostOnce() throws Exception {
        create(true);
        AfterSaleApplicationBO last = MerchantContext.callAs(merchant, () -> {
            assertThat(settle(request())).isTrue();
            assertThat(settle(request())).isTrue();
            return request();
        });
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        Callable<Boolean> callback = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return MerchantContext.callAs(merchant, () -> settle(last));
        };
        try {
            var left = pool.submit(callback);
            var right = pool.submit(callback);
            assertThat(List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(false, true);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        MerchantContext.runAs(merchant, () -> {
            assertState(3, "REFUNDED", OrderStatus.CLOSED);
            assertThat(settle(last)).isFalse();
        });
    }

    private List<Integer> orderVersions() {
        return jdbc.sql("SELECT version FROM ord_order WHERE merchant_id = ? ORDER BY id")
                .param(merchant).query(Integer.class).list();
    }

    private AfterSaleApplicationBO request() {
        return transactions.execute(tx -> apply(AfterSaleType.REFUND_ONLY));
    }

    private AfterSaleApplicationBO apply(AfterSaleType type) {
        return applications.apply(shop, customer, type, List.of(new AfterSaleSelectionBO(item, 1)), "退货", null);
    }

    private boolean settle(AfterSaleApplicationBO intent) {
        return transactions.execute(tx -> settlement.settleApplication(shop, warehouse, customer, intent));
    }

    private void assertState(int count, String reverse, OrderStatus status) {
        boolean closed = status == OrderStatus.CLOSED;
        var child = orders.selectItemOrderById(item, warehouse);
        var parent = orders.selectShopOrderByIdOnly(shop);
        assertThat(child.getRefundedQuantity()).isEqualTo(count);
        assertThat(child.getRefundedAmount()).isEqualTo(0L);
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
                .param(member).query(Integer.class).single()).isEqualTo(10 * count / 3);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM inv_stock_ledger WHERE merchant_id = ? AND biz_type = 'REFUND_RETURN'")
                .param(merchant).query(Integer.class).single()).isEqualTo(count);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE member_id = ? AND biz_type = 'USE_RETURN'")
                .param(member).query(Integer.class).single()).isEqualTo(count);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ?")
                .params(merchant, SmsNotificationEvent.TOPIC).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM pay_refund WHERE merchant_id = ?")
                .param(merchant).query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("""
                SELECT COUNT(*) FROM ord_order_operate_log WHERE order_id = ? AND operate_type = 'REFUND_SUCCESS'
                AND operator_type = 'SYSTEM' AND from_content->>'$.status' = 'REFUNDING'
                AND to_content->>'$.status' = 'REFUNDED' AND to_content->>'$.refundAmount' = '0'
                """).param(shop).query(Integer.class).single()).isEqualTo(count);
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
            parent.setPromotionDetail("{\"memberCouponId\":\"" + coupon + "\",\"couponAmount\":20}");
            if (selfPickup) {
                parent.setPickupLocationId(store);
            }
            assertThat(orders.insertShopOrder(parent)).isOne();
            var snapshot = ItemSnapshot.builder().md5(UUID.randomUUID().toString().replace("-", ""))
                    .title("商品").imageKey("item.png").specText("标准").specJson("{}").optionsJson("[]")
                    .originalPrice(10L).price(10L).sevenDayReturn(true).presaleLeadMinutes(0).detail("{}").build();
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
            jdbc.sql("UPDATE mbr_member SET points_balance = 10 WHERE id = ?").param(member).update();
            points.use(member, 10, shopNo);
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
        var order = new Order();
        order.setId(ids.nextId());
        order.setOrderNo(numbers.next());
        order.setLevel(level);
        order.setCustomerId(customer);
        order.setMemberId(member);
        order.setLocationId(warehouse);
        order.setFulfillmentType(selfPickup ? "PICKUP" : "EXPRESS");
        order.setQuantity(3);
        order.setGoodsAmount(30L);
        order.setPromotionAmount(20L);
        order.setPointsUsed(10);
        order.setPointsAmount(10L);
        order.setFreightAmount(0L);
        order.setPayAmount(0L);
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
