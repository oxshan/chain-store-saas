package com.chainstore.app.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.store.api.PickupSlotApi;
import com.chainstore.store.api.StoreErrorCode;
import com.chainstore.store.api.dto.PickupSlot;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 自提时段高并发防超约与幂等释放集成测试：
 * 100 并发预约同一个容量 10 的时段，只有 10 个成功，其余 90 个返回 PICKUP_SLOT_FULL（132003）。
 */
@Timeout(60)
class PickupSlotConcurrencyTest extends IntegrationTest {

    private static final long MERCHANT_ID = 3201L;
    private static final long LOCATION_ID = 3201001L;
    private static final LocalTime SLOT_START = LocalTime.of(10, 0);

    @Autowired
    PickupSlotApi pickupSlotApi;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    Clock clock;

    private LocalDate slotDate;

    @BeforeEach
    void setUp() {
        slotDate = LocalDate.now(clock).plusDays(2);
        ensureMerchant(MERCHANT_ID);
        jdbc.sql("DELETE FROM store_pickup_slot_reservation WHERE merchant_id = ?").param(MERCHANT_ID).update();
        jdbc.sql("DELETE FROM store_pickup_slot_booking WHERE merchant_id = ?").param(MERCHANT_ID).update();
        jdbc.sql("DELETE FROM store_pickup_blackout WHERE merchant_id = ?").param(MERCHANT_ID).update();
        jdbc.sql("DELETE FROM store_pickup_slot_rule WHERE merchant_id = ?").param(MERCHANT_ID).update();
        jdbc.sql("DELETE FROM store_location WHERE merchant_id = ?").param(MERCHANT_ID).update();

        jdbc.sql("""
                INSERT INTO store_location (id, merchant_id, type, is_hq_warehouse, name, code, pickup_enabled, status,
                    created_at, updated_at)
                VALUES (?, ?, 'STORE', 0, '并发测试店', 'C001', 1, 'ACTIVE', NOW(3), NOW(3))
                """).params(LOCATION_ID, MERCHANT_ID).update();

        jdbc.sql("""
                INSERT INTO store_pickup_slot_rule (id, merchant_id, location_id, weekdays, start_time, end_time,
                    slot_minutes, capacity_per_slot, created_at, updated_at)
                VALUES (?, ?, ?, '1,2,3,4,5,6,7', '10:00:00', '12:00:00', 60, 10, NOW(3), NOW(3))
                """).params(32010010L, MERCHANT_ID, LOCATION_ID).update();
    }

    @Test
    void hundredConcurrentReservationsForCapacityTenAllowsExactlyTen() throws Exception {
        int threads = 100;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger fullRejected = new AtomicInteger();
        AtomicInteger unexpectedErrors = new AtomicInteger();

        try {
            List<Future<?>> futures = new ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                String bizNo = "CONC-ORD-" + i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    try {
                        if (!start.await(15, TimeUnit.SECONDS)) {
                            unexpectedErrors.incrementAndGet();
                            return;
                        }
                        MerchantContext.runAs(MERCHANT_ID, () -> tx.executeWithoutResult(status ->
                                pickupSlotApi.reserve(LOCATION_ID, slotDate, SLOT_START, bizNo)));
                        succeeded.incrementAndGet();
                    } catch (BizException e) {
                        if (e.errorCode() == StoreErrorCode.PICKUP_SLOT_FULL) {
                            fullRejected.incrementAndGet();
                        } else {
                            unexpectedErrors.incrementAndGet();
                        }
                    } catch (Throwable t) {
                        unexpectedErrors.incrementAndGet();
                    }
                }));
            }

            assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }

        assertThat(unexpectedErrors.get()).isZero();
        assertThat(succeeded.get()).isEqualTo(10);
        assertThat(fullRejected.get()).isEqualTo(90);

        Integer booked = jdbc.sql("""
                SELECT booked FROM store_pickup_slot_booking
                WHERE merchant_id = ? AND location_id = ? AND slot_date = ? AND slot_start = ?
                """).params(MERCHANT_ID, LOCATION_ID, slotDate, SLOT_START).query(Integer.class).single();
        assertThat(booked).isEqualTo(10);

        Long reservedCount = jdbc.sql("""
                SELECT COUNT(*) FROM store_pickup_slot_reservation
                WHERE merchant_id = ? AND status = 'RESERVED'
                """).param(MERCHANT_ID).query(Long.class).single();
        assertThat(reservedCount).isEqualTo(10L);

        List<PickupSlot> slots = MerchantContext.callAs(MERCHANT_ID,
                () -> pickupSlotApi.listAvailable(LOCATION_ID, LocalDateTime.of(slotDate, LocalTime.of(9, 0)), 1));
        assertThat(slots).hasSize(2);
        assertThat(slots.get(0).getRemaining()).isEqualTo(0);
        assertThat(slots.get(1).getRemaining()).isEqualTo(10);
    }

    @Test
    void reserveAndReleaseAreIdempotentAndReleasedBizNoCannotReReserve() {
        MerchantContext.runAs(MERCHANT_ID, () -> tx.executeWithoutResult(status -> {
            pickupSlotApi.reserve(LOCATION_ID, slotDate, SLOT_START, "IDEMP-1");
            // 重复 reserve 不多占名额
            pickupSlotApi.reserve(LOCATION_ID, slotDate, SLOT_START, "IDEMP-1");
        }));

        Integer bookedAfterDup = jdbc.sql("""
                SELECT booked FROM store_pickup_slot_booking
                WHERE merchant_id = ? AND location_id = ? AND slot_date = ? AND slot_start = ?
                """).params(MERCHANT_ID, LOCATION_ID, slotDate, SLOT_START).query(Integer.class).single();
        assertThat(bookedAfterDup).isEqualTo(1);

        MerchantContext.runAs(MERCHANT_ID, () -> tx.executeWithoutResult(status -> {
            pickupSlotApi.release("IDEMP-1");
            // 重复 release 无副作用
            pickupSlotApi.release("IDEMP-1");
            // 不存在的 bizNo 无副作用
            pickupSlotApi.release("NON-EXISTENT");
        }));

        Integer bookedAfterRelease = jdbc.sql("""
                SELECT booked FROM store_pickup_slot_booking
                WHERE merchant_id = ? AND location_id = ? AND slot_date = ? AND slot_start = ?
                """).params(MERCHANT_ID, LOCATION_ID, slotDate, SLOT_START).query(Integer.class).single();
        assertThat(bookedAfterRelease).isEqualTo(0);

        // 已释放的 bizNo 不能再次占用
        assertThatThrownBy(() -> MerchantContext.runAs(MERCHANT_ID, () -> tx.executeWithoutResult(status ->
                pickupSlotApi.reserve(LOCATION_ID, slotDate, SLOT_START, "IDEMP-1"))))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(StoreErrorCode.PICKUP_SLOT_UNAVAILABLE);
    }
}
