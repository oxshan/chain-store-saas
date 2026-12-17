package com.chainstore.app.order;

import static com.chainstore.fulfillment.api.FulfillmentErrorCode.PICKUP_CODE_VOID;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_VERIFIABLE;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.ErrorCode;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.order.dto.PickupVerifyReqDTO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.service.MerchantPickupService;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundPickupService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(45)
class RefundPickupIntegrationTest extends IntegrationTest {

    private static final long LOCATION = 82;
    private static final long PICKUP = 83;
    private static final long CUSTOMER = 71;

    @Autowired RefundPickupService refunds;
    @Autowired OrderAfterSaleService afterSales;
    @Autowired MerchantPickupService pickup;
    @Autowired PickupCodeApi codes;
    @Autowired AfterSaleMapper sales;
    @Autowired AfterSaleItemMapper lines;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcClient jdbc;

    private long merchant;
    private long shop;
    private long item;
    private String number;
    private String code;

    @BeforeEach
    void prepare() {
        merchant = ids.nextId();
        ensureMerchant(merchant);
        shop = ids.nextId();
        item = ids.nextId();
        number = numbers.next();
    }

    @Test
    void freeUnitsAndPendingRefundKeepSlotUntilFinalSuccess() {
        MerchantContext.runAs(merchant, () -> {
            createOrder(0, "PICKUP");
            long first = request(1, 0);
            success(first);
            assertReserved();
            long last = request(1, 0);
            replay(first);
            reject(ORDER_STATUS_CONFLICT, () -> replay(last));
            assertReserved();
            success(last);
            replay(first);
            replay(last);
            assertReleased();
        });
    }

    @Test
    void expressNeverTouchesPickupResources() {
        MerchantContext.runAs(merchant, () -> {
            createOrder(100, "EXPRESS");
            success(request(2, 100));
            assertReserved();
        });
    }

    @Test
    void consistentVerificationKeepsOriginalHistoryAndBooking() {
        MerchantContext.runAs(merchant, () -> {
            createOrder(100, "PICKUP");
            StaffContext.set(new StaffAccess(12, 13, "CLERK", false, Set.of(PICKUP), Set.of()));
            try {
                pickup.verify(new PickupVerifyReqDTO(code));
            } finally {
                StaffContext.clear();
            }
            var verified = codes.findByShopOrderId(shop).orElseThrow();
            assertThat(verified.getStatus()).isEqualTo(PickupCodeStatus.USED);
            long sale = request(2, 100);
            success(sale);
            replay(sale);
            assertThat(codes.findByShopOrderId(shop)).contains(verified);
            assertSlot(merchant, PICKUP, number, "RESERVED", 2);
        });
    }

    @Test
    void scopesReleaseToMerchantOriginalStoreAndShopNumber() {
        MerchantContext.runAs(merchant, () -> {
            createOrder(100, "PICKUP");
            long foreign = ids.nextId();
            String another = numbers.next();
            String sameStore = numbers.next();
            reserve(foreign, PICKUP, number);
            reserve(merchant, LOCATION, another);
            insertReservation(merchant, PICKUP, sameStore);
            long sale = request(2, 100);
            assertThatThrownBy(() -> refunds.releaseIfFullyRefunded(shop, LOCATION, CUSTOMER, sale))
                    .isInstanceOf(IllegalTransactionStateException.class);
            MerchantContext.runAs(foreign, () -> reject(ORDER_NOT_FOUND, () -> replay(sale)));
            hidden(PICKUP, CUSTOMER, sale);
            hidden(LOCATION, CUSTOMER + 1, sale);
            hidden(LOCATION, CUSTOMER, ids.nextId());
            assertReserved();
            success(sale);
            replay(sale);
            assertReleased();
            assertSlot(foreign, PICKUP, number, "RESERVED", 2);
            assertSlot(merchant, LOCATION, another, "RESERVED", 2);
            assertSlot(merchant, PICKUP, sameStore, "RESERVED", 1);
        });
    }

    @Test
    void rollsBackBothResourcesAndSuccessThenRetries() {
        MerchantContext.runAs(merchant, () -> {
            createOrder(100, "PICKUP");
            long sale = request(2, 100);
            reject(ORDER_STATUS_CONFLICT, () -> transactions.executeWithoutResult(tx -> {
                afterSales.lockAndReview(shop, LOCATION, CUSTOMER);
                mark(sale);
                refunds.releaseIfFullyRefunded(shop, LOCATION, CUSTOMER, sale);
            }));
            transactions.executeWithoutResult(tx -> {
                success(sale);
                assertReleased();
                tx.setRollbackOnly();
            });
            assertReserved();
            assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER).getFirst().getStatus())
                    .isEqualTo(AfterSaleStatus.REFUNDING);
            success(sale);
            assertReleased();
        });
    }

    @Test
    void wrongPickupStoreAndInconsistentHistoryDoNotRelease() {
        MerchantContext.runAs(merchant, () -> {
            createOrder(100, "PICKUP");
            long sale = request(2, 100);
            jdbc.sql("UPDATE ord_order SET pickup_location_id = ? WHERE id = ?").params(LOCATION, shop).update();
            reject(ORDER_STATUS_CONFLICT, () -> success(sale));
            assertReserved();
            jdbc.sql("UPDATE ord_order SET pickup_location_id = ? WHERE id = ?").params(PICKUP, shop).update();
            jdbc.sql("UPDATE ord_after_sale_item SET refund_amount = 99 WHERE after_sale_id = ?").param(sale).update();
            jdbc.sql("UPDATE ord_after_sale SET refund_amount = 99 WHERE id = ?").param(sale).update();
            reject(ORDER_STATUS_CONFLICT, () -> success(sale));
            assertReserved();
        });
    }

    @Test
    void verificationCannotCommitAlongsideRefundAndConcurrentReplay() throws Exception {
        long sale = MerchantContext.callAs(merchant, () -> {
            createOrder(100, "PICKUP");
            return request(2, 100);
        });
        var barrier = new CyclicBarrier(3);
        var pool = Executors.newFixedThreadPool(3);
        try {
            var verification = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return MerchantContext.callAs(merchant, this::verifyCode);
            });
            var first = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return MerchantContext.callAs(merchant, () -> success(sale));
            });
            var second = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return MerchantContext.callAs(merchant, () -> success(sale));
            });
            assertThat(first.get(15, TimeUnit.SECONDS) + second.get(15, TimeUnit.SECONDS)).isOne();
            assertThat(verification.get(15, TimeUnit.SECONDS)).isIn(ORDER_NOT_VERIFIABLE, PICKUP_CODE_VOID);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        MerchantContext.runAs(merchant, () -> {
            assertReleased();
            assertThat(verifyCode()).isEqualTo(PICKUP_CODE_VOID);
        });
    }

    private ErrorCode verifyCode() {
        StaffContext.set(new StaffAccess(12, 13, "CLERK", false, Set.of(PICKUP), Set.of()));
        try {
            pickup.verify(new PickupVerifyReqDTO(code));
            throw new AssertionError("退款中的自提单不能核销");
        } catch (BizException failure) {
            return failure.errorCode();
        } finally {
            StaffContext.clear();
        }
    }

    private void hidden(long location, long customer, long sale) {
        reject(ORDER_NOT_FOUND, () -> transactions.executeWithoutResult(tx ->
                refunds.releaseIfFullyRefunded(shop, location, customer, sale)));
    }

    private void reject(ErrorCode expected, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(expected));
    }

    private void replay(long sale) {
        transactions.executeWithoutResult(tx -> refunds.releaseIfFullyRefunded(shop, LOCATION, CUSTOMER, sale));
    }

    private int success(long sale) {
        return transactions.execute(tx -> {
            afterSales.lockAndReview(shop, LOCATION, CUSTOMER);
            int changed = mark(sale);
            afterSales.synchronize(shop, LOCATION, CUSTOMER);
            refunds.releaseIfFullyRefunded(shop, LOCATION, CUSTOMER, sale);
            return changed;
        });
    }

    private int mark(long sale) {
        return sales.markRefunded(sale, shop, LOCATION, LocalDateTime.now(clock), null);
    }

    private long request(int quantity, long cash) {
        return transactions.execute(tx -> {
            afterSales.lockAndReview(shop, LOCATION, CUSTOMER);
            var sale = new AfterSale();
            sale.setId(ids.nextId());
            sale.setAfterSaleNo(numbers.next());
            sale.setShopOrderId(shop);
            sale.setLocationId(LOCATION);
            sale.setType(AfterSaleType.REFUND_ONLY);
            sale.setStatus(AfterSaleStatus.REFUNDING);
            sale.setReason("未取货");
            sale.setRefundAmount(cash);
            sale.setRefundPoints(0);
            sale.setCreatedAt(LocalDateTime.now(clock));
            assertThat(sales.insertForShop(sale, CUSTOMER)).isOne();
            var line = new AfterSaleItem();
            line.setId(ids.nextId());
            line.setAfterSaleId(sale.getId());
            line.setItemOrderId(item);
            line.setQuantity(quantity);
            line.setRefundAmount(cash);
            line.setRefundPoints(0);
            line.setCreatedAt(sale.getCreatedAt());
            assertThat(lines.insertForShop(line, shop, LOCATION)).isOne();
            afterSales.synchronize(shop, LOCATION, CUSTOMER);
            return sale.getId();
        });
    }

    private void createOrder(long cash, String fulfillment) {
        long pay = ids.nextId();
        insertOrder(pay, numbers.next(), "PAY", null, null, cash, fulfillment);
        insertOrder(shop, number, "SHOP", pay, pay, cash, fulfillment);
        insertOrder(item, numbers.next(), "ITEM", shop, pay, cash, fulfillment);
        code = codes.createForOrder(shop, PICKUP).getCode();
        reserve(merchant, PICKUP, number);
    }

    private void insertOrder(long id, String orderNo, String level, Long parent, Long pay, long cash, String type) {
        jdbc.sql("""
                INSERT INTO ord_order (id, merchant_id, order_no, level, parent_order_id, pay_order_id,
                    customer_id, member_id, location_id, pickup_location_id, fulfillment_type, quantity,
                    goods_amount, promotion_amount, points_used, points_amount, freight_amount, pay_amount,
                    status, reverse_status, refunded_quantity, refunded_amount, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 90, ?, ?, ?, 2, ?, 0, 0, 0, 0, ?, 'PAID', 'NONE', 0, 0, NOW(3), NOW(3))
                """).params(id, merchant, orderNo, level, parent, pay, CUSTOMER, LOCATION, PICKUP, type, cash, cash)
                .update();
    }

    private void reserve(long owner, long location, String bizNo) {
        jdbc.sql("""
                INSERT INTO store_pickup_slot_booking (id, merchant_id, location_id, slot_date, slot_start,
                    capacity, booked, created_at, updated_at)
                VALUES (?, ?, ?, CURRENT_DATE, '09:00', 3, 2, NOW(3), NOW(3))
                """).params(ids.nextId(), owner, location).update();
        insertReservation(owner, location, bizNo);
    }

    private void insertReservation(long owner, long location, String bizNo) {
        jdbc.sql("""
                INSERT INTO store_pickup_slot_reservation (id, merchant_id, location_id, slot_date, slot_start,
                    biz_no, status, created_at, updated_at)
                VALUES (?, ?, ?, CURRENT_DATE, '09:00', ?, 'RESERVED', NOW(3), NOW(3))
                """).params(ids.nextId(), owner, location, bizNo).update();
    }

    private void assertReserved() {
        assertThat(codes.findByShopOrderId(shop).orElseThrow().getStatus()).isEqualTo(PickupCodeStatus.UNUSED);
        assertSlot(merchant, PICKUP, number, "RESERVED", 2);
    }

    private void assertReleased() {
        assertThat(codes.findByShopOrderId(shop).orElseThrow().getStatus()).isEqualTo(PickupCodeStatus.VOID);
        assertSlot(merchant, PICKUP, number, "RELEASED", 1);
    }

    private void assertSlot(long owner, long location, String bizNo, String state, int booked) {
        assertThat(jdbc.sql("""
                SELECT status FROM store_pickup_slot_reservation
                WHERE merchant_id = ? AND location_id = ? AND biz_no = ?
                """).params(owner, location, bizNo).query(String.class).single()).isEqualTo(state);
        assertThat(jdbc.sql("SELECT booked FROM store_pickup_slot_booking WHERE merchant_id = ? AND location_id = ?")
                .params(owner, location).query(Integer.class).single()).isEqualTo(booked);
    }
}
