package com.chainstore.app.order;

import static com.chainstore.common.tenant.MerchantContext.runAs;
import static com.chainstore.order.enums.OrderFulfillmentType.EXPRESS;
import static com.chainstore.order.enums.OrderFulfillmentType.PICKUP;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.ErrorCode;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.inventory.api.InventoryErrorCode;
import com.chainstore.marketing.api.MarketingErrorCode;
import com.chainstore.member.api.MemberErrorCode;
import com.chainstore.member.api.dto.PointsQuoteDTO;
import com.chainstore.order.bo.CheckoutBO;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.bo.OrderQuoteBO;
import com.chainstore.order.bo.OrderReservationBO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.service.OrderReservationService;
import com.chainstore.order.service.impl.PricingAmounts;
import com.chainstore.product.api.dto.SellableSku;
import com.chainstore.store.api.StoreErrorCode;
import com.chainstore.store.api.dto.PickupSlot;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

class OrderReservationIntegrationTest extends IntegrationTest {

    @Autowired OrderReservationService reservations;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcClient jdbc;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired Clock clock;

    private long merchant;
    private long store;
    private long warehouse;
    private long sku;
    private long customer;
    private long member;
    private long coupon;
    private PickupSlot slot;

    @BeforeEach
    void prepare() {
        merchant = ids.nextId();
        store = ids.nextId();
        warehouse = ids.nextId();
        sku = ids.nextId();
        customer = ids.nextId();
        member = ids.nextId();
        coupon = ids.nextId();
        LocalDate tomorrow = LocalDate.now(clock).plusDays(1);
        slot = PickupSlot.builder().date(tomorrow).start(LocalTime.of(10, 0)).end(LocalTime.of(11, 0)).build();
        seedStock(merchant, sku);
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled,
                    status, created_at, updated_at)
                VALUES (?, ?, 'STORE', 0, '自提店', 'P1', 1, 'ACTIVE', NOW(3), NOW(3))
                """).params(store, merchant).update();
        jdbc.sql("""
                INSERT INTO store_pickup_slot_rule (id, merchant_id, location_id, weekdays, start_time, end_time,
                    slot_minutes, capacity_per_slot, created_at, updated_at)
                VALUES (?, ?, ?, '1,2,3,4,5,6,7', '10:00', '12:00', 60, 1, NOW(3), NOW(3))
                """).params(ids.nextId(), merchant, store).update();
        jdbc.sql("""
                INSERT INTO mbr_member (id, merchant_id, customer_id, points_balance, joined_at, created_at, updated_at)
                VALUES (?, ?, ?, 100, NOW(3), NOW(3), NOW(3))
                """).params(member, merchant, customer).update();
        jdbc.sql("""
                INSERT INTO mkt_member_coupon (id, merchant_id, template_id, customer_id, member_id, status,
                    valid_start, valid_end, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'UNUSED', ?, ?, NOW(3), NOW(3))
                """).params(coupon, merchant, ids.nextId(), customer, member, tomorrow.minusDays(2), tomorrow.plusDays(1))
                .update();
    }

    private void seedStock(long tenant, long skuId) {
        jdbc.sql("""
                INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                VALUES (?, ?, ?, ?, 3, NOW(3), NOW(3))
                """).params(ids.nextId(), tenant, warehouse, skuId).update();
    }

    @Test
    void sharedStockPickupReservesOnceEvenWithZeroCouponAmount() {
        var request = request(PICKUP, sku, coupon, 30).build();
        reserve(merchant, request);
        reserve(merchant, request);
        assertResources(request, true);
    }

    @Test
    void expressSkipsPickupButReservesOtherResources() {
        var request = request(EXPRESS, sku, coupon, 30).build();
        reserve(merchant, request);
        assertResources(request, true);
    }

    @Test
    void rejectsMissingTransaction() {
        var request = request(PICKUP, sku, coupon, 30).build();
        assertThatThrownBy(() -> runAs(merchant, () -> reservations.reserve(request)))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertResources(request, false);
    }

    @Test
    void pointsFailureRollsBackStockBookingAndCoupon() {
        var request = request(PICKUP, sku, coupon, 101).build();
        assertFailure(merchant, request, MemberErrorCode.POINTS_INSUFFICIENT);
        assertResources(request, false);
    }

    @Test
    void outerRollbackUndoesAllFourSteps() {
        var request = request(PICKUP, sku, coupon, 30).build();
        runAs(merchant, () -> transactions.executeWithoutResult(status -> {
            reservations.reserve(request);
            assertResources(request, true);
            status.setRollbackOnly();
        }));
        assertResources(request, false);
    }

    @Test
    void anotherMerchantCannotReserveStockStoreCouponOrPoints() {
        long other = ids.nextId();
        var pickup = request(PICKUP, sku, coupon, 30).build();
        assertFailure(other, pickup, InventoryErrorCode.STOCK_NOT_ENOUGH);
        seedStock(other, sku);
        assertFailure(other, pickup, StoreErrorCode.LOCATION_NOT_FOUND);
        assertFailure(other, request(EXPRESS, sku, coupon, 30).build(), MarketingErrorCode.MEMBER_COUPON_NOT_FOUND);
        assertFailure(other, request(EXPRESS, sku, null, 30).build(), MemberErrorCode.MEMBER_NOT_FOUND);
        assertThat(available(other)).isEqualTo(3);
        assertResources(pickup, false);
    }

    @Test
    void anotherStoreCannotUseTheSameMerchantsPickupRule() {
        long otherStore = ids.nextId();
        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled,
                    status, created_at, updated_at)
                VALUES (?, ?, 'STORE', 0, '另一门店', 'P2', 1, 'ACTIVE', NOW(3), NOW(3))
                """).params(otherStore, merchant).update();
        var request = request(PICKUP, sku, coupon, 30).storeId(otherStore).build();
        assertFailure(merchant, request, StoreErrorCode.PICKUP_SLOT_UNAVAILABLE);
        assertResources(request, false);
    }

    @Test
    void anotherCustomerCannotLockCoupon() {
        var request = request(PICKUP, sku, coupon, 30).customerId(ids.nextId()).build();
        assertFailure(merchant, request, MarketingErrorCode.MEMBER_COUPON_NOT_FOUND);
        assertResources(request, false);
    }

    @Test
    void onlyOneExpressOrderCanTakeLastStock() throws Exception {
        race(request(EXPRESS, sku, null, 0).build(), request(EXPRESS, sku, null, 0).build(),
                InventoryErrorCode.STOCK_NOT_ENOUGH);
        assertThat(available(merchant)).isZero();
        assertThat(booked()).isEmpty();
    }

    @Test
    void differentSkusCompeteForLastSlotAndLoserGetsStockBack() throws Exception {
        long otherSku = ids.nextId();
        seedStock(merchant, otherSku);
        race(request(PICKUP, sku, null, 0).build(), request(PICKUP, otherSku, null, 0).build(),
                StoreErrorCode.PICKUP_SLOT_FULL);
        assertThat(available(merchant)).isEqualTo(3);
        assertThat(booked()).containsExactly(1);
        assertThat(jdbc.sql("SELECT biz_no FROM store_pickup_slot_reservation WHERE merchant_id = ?")
                .param(merchant).query(String.class).list()).isEqualTo(stockOrders());
    }

    private void race(OrderReservationBO first, OrderReservationBO second, ErrorCode failure) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var barrier = new CyclicBarrier(2);
        try {
            var left = pool.submit(() -> compete(first, barrier));
            var right = pool.submit(() -> compete(second, barrier));
            int leftCode = left.get(15, SECONDS);
            int rightCode = right.get(15, SECONDS);
            assertThat(List.of(leftCode, rightCode)).containsExactlyInAnyOrder(0, failure.code());
            assertThat(stockOrders()).containsExactly((leftCode == 0 ? first : second).getShopOrderNo());
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, SECONDS)).isTrue();
        }
    }

    private int compete(OrderReservationBO request, CyclicBarrier barrier) throws Exception {
        barrier.await(5, SECONDS);
        try {
            reserve(merchant, request);
            return 0;
        } catch (BizException exception) {
            return exception.code();
        }
    }

    private void assertFailure(long tenant, OrderReservationBO request, ErrorCode expected) {
        assertThatThrownBy(() -> reserve(tenant, request)).isInstanceOfSatisfying(BizException.class,
                exception -> assertThat(exception.errorCode()).isEqualTo(expected));
    }

    private void reserve(long tenant, OrderReservationBO request) {
        runAs(tenant, () -> transactions.executeWithoutResult(status -> reservations.reserve(request)));
    }

    private OrderReservationBO.OrderReservationBOBuilder request(OrderFulfillmentType type, long skuId,
            Long couponId, int used) {
        var sellable = SellableSku.builder().skuId(skuId).hqSkuId(skuId).price(100L).build();
        var items = List.of(new CheckoutItemBO(1L, sellable, 1, List.of()),
                new CheckoutItemBO(2L, sellable, 2, List.of()));
        var totals = new PricingAmounts(3, 300L, 0L, 0L, used, (long) used, 0L, 300L - used);
        String detail = couponId == null ? "{\"couponAmount\":0}"
                : "{\"memberCouponId\":\"" + couponId + "\",\"couponAmount\":0}";
        var quote = new OrderQuoteBO(List.of(), totals, List.of(), new PointsQuoteDTO(120, 120), detail);
        var checkout = CheckoutBO.builder().stockLocationId(warehouse).items(items).quote(quote).build();
        return OrderReservationBO.builder().checkout(checkout).customerId(customer).memberId(member)
                .shopOrderId(ids.nextId()).shopOrderNo(Long.toString(ids.nextId())).storeId(store)
                .fulfillmentType(type).pickupSlot(type == PICKUP ? slot : null);
    }

    private int available(long tenant) {
        return jdbc.sql("SELECT SUM(available) FROM inv_sku_stock WHERE merchant_id = ? AND location_id = ?")
                .params(tenant, warehouse).query(Integer.class).single();
    }

    private List<Integer> booked() {
        return jdbc.sql("SELECT booked FROM store_pickup_slot_booking WHERE merchant_id = ? AND location_id = ?")
                .params(merchant, store).query(Integer.class).list();
    }

    private List<String> stockOrders() {
        return jdbc.sql("""
                SELECT biz_no FROM inv_stock_ledger WHERE merchant_id = ? AND location_id = ?
                    AND biz_type = 'ORDER_DEDUCT' AND change_qty = -3
                """).params(merchant, warehouse).query(String.class).list();
    }

    private void assertResources(OrderReservationBO request, boolean reserved) {
        String orderNo = request.getShopOrderNo();
        boolean pickup = reserved && request.getFulfillmentType() == PICKUP;
        assertThat(available(merchant)).isEqualTo(reserved ? 0 : 3);
        assertThat(stockOrders()).isEqualTo(reserved ? List.of(orderNo) : List.of());
        assertThat(booked()).isEqualTo(pickup ? List.of(1) : List.of());
        assertThat(jdbc.sql("""
                SELECT biz_no FROM store_pickup_slot_reservation WHERE merchant_id = ? AND location_id = ?
                    AND status = 'RESERVED'
                """).params(merchant, store).query(String.class).list()).isEqualTo(pickup ? List.of(orderNo) : List.of());
        assertThat(jdbc.sql("SELECT status FROM mkt_member_coupon WHERE id = ?")
                .param(coupon).query(String.class).single()).isEqualTo(reserved ? "LOCKED" : "UNUSED");
        assertThat(jdbc.sql("SELECT shop_order_id FROM mkt_member_coupon WHERE id = ?")
                .param(coupon).query(Long.class).optional().orElse(null)).isEqualTo(reserved ? request.getShopOrderId() : null);
        assertThat(jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?")
                .param(member).query(Integer.class).single()).isEqualTo(reserved ? 70 : 100);
        assertThat(jdbc.sql("""
                SELECT biz_no FROM mbr_points_ledger WHERE merchant_id = ? AND member_id = ?
                    AND biz_type = 'USE' AND change_points = -30
                """).params(merchant, member).query(String.class).list()).isEqualTo(reserved ? List.of(orderNo) : List.of());
    }
}
