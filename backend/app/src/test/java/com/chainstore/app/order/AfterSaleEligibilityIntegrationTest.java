package com.chainstore.app.order;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.enums.AfterSaleStatus.PENDING_REVIEW;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDED;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDING;
import static com.chainstore.order.enums.AfterSaleType.REFUND_ONLY;
import static com.chainstore.order.enums.AfterSaleType.RETURN_REFUND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.AfterSaleAvailabilityBO;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.service.AfterSaleEligibilityService;
import com.chainstore.order.service.OrderAfterSaleService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

class AfterSaleEligibilityIntegrationTest extends IntegrationTest {

    private static final long CUSTOMER = 71;
    private static final long LOCATION = 82;

    @Autowired AfterSaleEligibilityService eligibility;
    @Autowired OrderAfterSaleService afterSales;
    @Autowired AfterSaleMapper sales;
    @Autowired AfterSaleItemMapper lines;
    @Autowired OrderMapper orders;
    @Autowired PickupCodeApi codes;
    @Autowired ShipmentApi shipments;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcClient jdbc;

    private long merchant;
    private long shop;
    private long pay;
    private long item;
    private long free;

    @BeforeEach
    void prepare() {
        merchant = ids.nextId();
        pay = ids.nextId();
        shop = ids.nextId();
        item = ids.nextId();
        free = ids.nextId();
        order(pay, "PAY", null, null, 7, 600, LOCATION);
        order(shop, "SHOP", pay, pay, 7, 600, LOCATION);
        order(item, "ITEM", shop, pay, 6, 600, LOCATION);
        order(free, "ITEM", shop, pay, 1, 0, LOCATION);
    }

    @Test
    void hidesForeignHiddenAndNonShopOrdersAndRejectsMixedLocations() {
        MerchantContext.runAs(ids.nextId(), () -> fails(ORDER_NOT_FOUND, () -> eligibility.inspect(shop, CUSTOMER)));
        MerchantContext.runAs(merchant, () -> {
            fails(ORDER_NOT_FOUND, () -> eligibility.inspect(shop, CUSTOMER + 1));
            fails(ORDER_NOT_FOUND, () -> eligibility.inspect(item, CUSTOMER));
            long otherPay = ids.nextId();
            long otherShop = ids.nextId();
            long otherItem = ids.nextId();
            order(otherPay, "PAY", null, null, 1, 0, LOCATION + 1);
            order(otherShop, "SHOP", otherPay, otherPay, 1, 0, LOCATION + 1);
            order(otherItem, "ITEM", otherShop, otherPay, 1, 0, LOCATION + 1);
            fails(ORDER_NOT_FOUND, () -> eligibility.check(shop, CUSTOMER, REFUND_ONLY,
                    List.of(new AfterSaleSelectionBO(item, 1), new AfterSaleSelectionBO(otherItem, 1))));
            jdbc.sql("UPDATE ord_order SET visible = 0 WHERE id = ?").param(shop).update();
            fails(ORDER_NOT_FOUND, () -> eligibility.inspect(shop, CUSTOMER));
        });
    }

    @Test
    void rejectsInactiveShopAndUnpaidParent() {
        MerchantContext.runAs(merchant, () -> {
            for (String status : List.of("CREATED", "CANCELED", "COMPLETED", "CLOSED")) {
                jdbc.sql("UPDATE ord_order SET status = ? WHERE id = ?").params(status, shop).update();
                fails(ORDER_STATUS_CONFLICT, () -> eligibility.inspect(shop, CUSTOMER));
            }
            jdbc.sql("UPDATE ord_order SET status = 'PAID' WHERE id = ?").param(shop).update();
            jdbc.sql("UPDATE ord_order SET status = 'CREATED' WHERE id = ?").param(pay).update();
            fails(ORDER_STATUS_CONFLICT, () -> eligibility.inspect(shop, CUSTOMER));
        });
    }

    @Test
    void previewDoesNotReserveAndSubmitRechecksDeliveryOnlyAcrossPackages() {
        MerchantContext.runAs(merchant, () -> {
            check(REFUND_ONLY, item, 6);
            shipment("DELIVERY", 1, 1);
            shipment("DELIVERY", 2, 2);
            shipment("RETURN", 3, 1);
            var submit = new TransactionTemplate(transactions.getTransactionManager());
            submit.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            fails(ORDER_STATUS_CONFLICT, () -> submit.executeWithoutResult(status -> check(REFUND_ONLY, item, 6)));
            submit.executeWithoutResult(status -> check(RETURN_REFUND, item, 3));
            check(REFUND_ONLY, item, 3);
            check(REFUND_ONLY, free, 1);
            fails(ORDER_STATUS_CONFLICT, () -> check(RETURN_REFUND, free, 1));
            assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER)).isEmpty();
            assertThat(orders.selectShopOrderById(shop, LOCATION).getVersion()).isZero();
            assertThat(orders.selectItemOrderById(item, LOCATION).getVersion()).isZero();
        });
    }

    @Test
    @Timeout(30)
    void submitSeesPartialDeliveryCommittedAfterEarlierReadAndRejectsOldSnapshots() throws InterruptedException {
        var pool = Executors.newSingleThreadExecutor();
        try {
            MerchantContext.runAs(merchant, () -> {
                var submit = new TransactionTemplate(transactions.getTransactionManager());
                submit.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
                submit.executeWithoutResult(transaction -> {
                    assertThat(shipments.sumShippedQtyByShopOrderId(shop)).isEmpty();
                    CompletableFuture.runAsync(() -> MerchantContext.runAs(merchant, () ->
                            transactions.executeWithoutResult(other -> {
                                orders.selectShopOrderByIdForUpdate(shop);
                                shipment("DELIVERY", 1, 2);
                            })), pool)
                            .orTimeout(10, TimeUnit.SECONDS).join();
                    assertThat(row().getRefundOnlyQuantity()).isEqualTo(4);
                });
                submit.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
                fails(ORDER_STATUS_CONFLICT, () -> submit.executeWithoutResult(status -> check(REFUND_ONLY, item, 1)));
            });
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void shippedZeroCashLineRemainsReturnableBesideClosedFullyRefundedLine() {
        MerchantContext.runAs(merchant, () -> {
            sale(REFUND_ONLY, REFUNDED, 6);
            jdbc.sql("UPDATE ord_order SET status = 'CLOSED' WHERE id = ?").param(item).update();
            jdbc.sql("UPDATE ord_order SET status = 'SHIPPED' WHERE id IN (?, ?, ?)").params(pay, shop, free).update();
            shipment("DELIVERY", 1, 1, free);
            check(RETURN_REFUND, free, 1);
            assertThat(row()).isEqualTo(new AfterSaleAvailabilityBO(0, 0, false, false));
            fails(ORDER_STATUS_CONFLICT, () -> check(REFUND_ONLY, item, 1));
            fails(ORDER_STATUS_CONFLICT, () -> check(RETURN_REFUND, item, 1));
        });
    }

    @Test
    void successfulAndPendingAmountsStayInTheirOwnBucketsAndReleaseIndependently() {
        MerchantContext.runAs(merchant, () -> {
            shipment("DELIVERY", 1, 3);
            sale(REFUND_ONLY, REFUNDED, 1);
            sale(RETURN_REFUND, REFUNDED, 1);
            assertThat(row()).isEqualTo(new AfterSaleAvailabilityBO(2, 2, false, false));
            long pending = sale(RETURN_REFUND, PENDING_REVIEW, 1);
            assertThat(row()).isEqualTo(new AfterSaleAvailabilityBO(2, 1, true, false));
            fails(ORDER_STATUS_CONFLICT, () -> check(REFUND_ONLY, item, 1));
            fails(ORDER_STATUS_CONFLICT, () -> check(RETURN_REFUND, item, 1));
            check(REFUND_ONLY, free, 1);
            release(pending, "REJECTED");
            long refund = sale(REFUND_ONLY, REFUNDING, 1);
            assertThat(row()).isEqualTo(new AfterSaleAvailabilityBO(1, 2, true, false));
            release(refund, "CANCELLED");
            assertThat(row()).isEqualTo(new AfterSaleAvailabilityBO(2, 2, false, false));
            check(RETURN_REFUND, item, 2);
            check(REFUND_ONLY, item, 2);
            fails(ORDER_STATUS_CONFLICT, () -> check(RETURN_REFUND, item, 3));
        });
    }

    @Test
    void pickupRequiresConsistentVerificationAndSeparatesUndecidedFromBlockedOrExhausted() {
        MerchantContext.runAs(merchant, () -> {
            jdbc.sql("UPDATE ord_order SET fulfillment_type = 'PICKUP' WHERE merchant_id = ?").param(merchant).update();
            fails(ORDER_STATUS_CONFLICT, this::row);
            var code = codes.createForOrder(shop, LOCATION);
            check(REFUND_ONLY, item, 6);
            fails(ORDER_STATUS_CONFLICT, () -> check(RETURN_REFUND, item, 1));
            var used = transactions.execute(status -> codes.verify(code.getCode(), LOCATION, 93));
            fails(ORDER_STATUS_CONFLICT, this::row);
            jdbc.sql("""
                    UPDATE ord_order SET status = 'RECEIVED', receive_type = 'PICKUP_VERIFY',
                        receive_time = ?, expired_at = ? WHERE merchant_id = ?
                    """).params(used.getVerifiedAt(), LocalDateTime.now(clock).plusDays(1), merchant).update();
            assertThat(row()).isEqualTo(new AfterSaleAvailabilityBO(0, 6, false, true));
            fails(ORDER_STATUS_CONFLICT, () -> check(REFUND_ONLY, item, 1));
            fails(ORDER_STATUS_CONFLICT, () -> check(RETURN_REFUND, item, 1));
            sale(RETURN_REFUND, REFUNDED, 2);
            assertThat(row()).isEqualTo(new AfterSaleAvailabilityBO(0, 4, false, true));
            long pending = sale(RETURN_REFUND, PENDING_REVIEW, 1);
            assertThat(row()).isEqualTo(new AfterSaleAvailabilityBO(0, 3, true, false));
            release(pending, "REJECTED");
            sale(RETURN_REFUND, REFUNDED, 4);
            assertThat(row()).isEqualTo(new AfterSaleAvailabilityBO(0, 0, false, false));
            jdbc.sql("UPDATE ord_order SET expired_at = ? WHERE id = ?")
                    .params(LocalDateTime.now(clock).minusSeconds(1), shop).update();
            fails(ORDER_STATUS_CONFLICT, this::row);
        });
    }

    private AfterSaleAvailabilityBO row() {
        return eligibility.inspect(shop, CUSTOMER).getItems().get(item);
    }

    private void check(AfterSaleType type, long id, int quantity) {
        var result = eligibility.check(shop, CUSTOMER, type, List.of(new AfterSaleSelectionBO(id, quantity)));
        assertThat(result.getItems()).containsOnlyKeys(item, free);
    }

    private void fails(OrderErrorCode expected, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                error -> assertThat(error.errorCode()).isEqualTo(expected));
    }

    private void order(long id, String level, Long parent, Long payId, int quantity, long amount, long location) {
        jdbc.sql("""
                INSERT INTO ord_order (id, merchant_id, order_no, level, parent_order_id, pay_order_id,
                    customer_id, member_id, location_id, fulfillment_type, quantity, goods_amount,
                    promotion_amount, points_used, points_amount, freight_amount, pay_amount,
                    status, reverse_status, refunded_quantity, refunded_amount, visible, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 90, ?, 'EXPRESS', ?, ?, 0, 0, 0, 0, ?,
                        'PAID', 'NONE', 0, 0, 1, NOW(3), NOW(3))
                """).params(id, merchant, numbers.next(), level, parent, payId, CUSTOMER, location,
                quantity, amount, amount).update();
    }

    private void shipment(String type, int sequence, int quantity) {
        shipment(type, sequence, quantity, item);
    }

    private void shipment(String type, int sequence, int quantity, long itemId) {
        long id = ids.nextId();
        jdbc.sql("""
                INSERT INTO ful_shipment (id, merchant_id, shop_order_id, shipment_type, package_seq,
                    company_code, waybill_no, shipped_by, shipped_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'SF', ?, 1, NOW(3), NOW(3), NOW(3))
                """).params(id, merchant, shop, type, sequence, "SF" + id).update();
        jdbc.sql("""
                INSERT INTO ful_shipment_item (id, merchant_id, shipment_id, item_order_id, quantity, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, id, itemId, quantity).update();
    }

    private long sale(AfterSaleType type, AfterSaleStatus status, int quantity) {
        AfterSale sale = new AfterSale();
        sale.setId(ids.nextId());
        sale.setShopOrderId(shop);
        sale.setLocationId(LOCATION);
        sale.setAfterSaleNo(numbers.next());
        sale.setType(type);
        sale.setStatus(status);
        sale.setReason("售后");
        sale.setRefundAmount(100L * quantity);
        sale.setRefundPoints(0);
        sale.setCreatedAt(LocalDateTime.now(clock));
        assertThat(sales.insertForShop(sale, CUSTOMER)).isOne();
        AfterSaleItem line = new AfterSaleItem();
        line.setId(ids.nextId());
        line.setAfterSaleId(sale.getId());
        line.setItemOrderId(item);
        line.setQuantity(quantity);
        line.setRefundAmount(sale.getRefundAmount());
        line.setRefundPoints(0);
        line.setCreatedAt(sale.getCreatedAt());
        assertThat(lines.insertForShop(line, shop, LOCATION)).isOne();
        synchronize();
        return sale.getId();
    }

    private void release(long id, String status) {
        jdbc.sql("UPDATE ord_after_sale SET status = ? WHERE id = ?").params(status, id).update();
        synchronize();
    }

    private void synchronize() {
        transactions.executeWithoutResult(status -> afterSales.synchronize(shop, LOCATION, CUSTOMER));
    }
}
