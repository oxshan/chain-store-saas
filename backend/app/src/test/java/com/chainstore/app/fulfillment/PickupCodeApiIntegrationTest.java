package com.chainstore.app.fulfillment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.common.web.PageResult;
import com.chainstore.fulfillment.api.FulfillmentErrorCode;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.fulfillment.api.dto.PickupRecordQueryDTO;
import java.time.Clock;
import java.time.LocalDateTime;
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
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** 自提核销码核心契约 MySQL 集成测试：幂等生成、CAS 并发核销、门店校验、作废、分页查询与商户隔离。 */
@Timeout(60)
class PickupCodeApiIntegrationTest extends IntegrationTest {

    private static final long MERCHANT_A = 7401L;
    private static final long MERCHANT_B = 7402L;
    private static final long LOC_A1 = 74_001L;
    private static final long LOC_A2 = 74_002L;
    private static final long LOC_B1 = 74_101L;
    private static final long STAFF_A1 = 740_001L;

    @Autowired
    PickupCodeApi pickupCodeApi;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    Clock clock;

    @BeforeEach
    void cleanUp() {
        ensureMerchant(MERCHANT_A);
        ensureMerchant(MERCHANT_B);
        jdbc.sql("DELETE FROM ful_pickup_code WHERE merchant_id IN (?, ?)").params(MERCHANT_A, MERCHANT_B).update();
    }

    @Test
    void requiresMerchantContextAndMandatoryTransactionForVerify() {
        assertThatThrownBy(() -> pickupCodeApi.createForOrder(740_100L, LOC_A1))
                .hasRootCauseInstanceOf(MissingMerchantContextException.class);
        assertThatThrownBy(() -> pickupCodeApi.findByShopOrderId(740_100L))
                .hasRootCauseInstanceOf(MissingMerchantContextException.class);

        PickupCodeDTO created = MerchantContext.callAs(MERCHANT_A, () -> pickupCodeApi.createForOrder(740_100L, LOC_A1));
        assertThatThrownBy(() -> MerchantContext.callAs(
                MERCHANT_A, () -> pickupCodeApi.verify(created.getCode(), LOC_A1, STAFF_A1)))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void createForOrderIsIdempotentUnderSerialAndConcurrentCalls() throws Exception {
        long shopOrderId = 740_201L;
        int threads = 12;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<PickupCodeDTO>> futures = new ArrayList<>(threads);
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    if (!start.await(15, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("start latch timeout");
                    }
                    return MerchantContext.callAs(MERCHANT_A, () -> pickupCodeApi.createForOrder(shopOrderId, LOC_A1));
                }));
            }
            assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<PickupCodeDTO> results = new ArrayList<>(threads);
            for (Future<PickupCodeDTO> f : futures) {
                results.add(f.get(20, TimeUnit.SECONDS));
            }
            PickupCodeDTO first = results.getFirst();
            assertThat(first.getCode()).matches("\\d{12}");
            assertThat(first.getStatus()).isEqualTo(PickupCodeStatus.UNUSED);
            assertThat(results).allSatisfy(dto -> {
                assertThat(dto.getId()).isEqualTo(first.getId());
                assertThat(dto.getCode()).isEqualTo(first.getCode());
            });
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }

        PickupCodeDTO again = MerchantContext.callAs(MERCHANT_A, () -> pickupCodeApi.createForOrder(shopOrderId, LOC_A1));
        assertThat(again.getCode()).isEqualTo(
                MerchantContext.callAs(MERCHANT_A, () -> pickupCodeApi.findByShopOrderId(shopOrderId)).orElseThrow().getCode());
    }

    @Test
    void verifyRejectsCrossLocationAndAllowsOnlyOneConcurrentWinner() throws Exception {
        PickupCodeDTO created = MerchantContext.callAs(MERCHANT_A, () -> pickupCodeApi.createForOrder(740_301L, LOC_A1));

        // 跨门店核销被拒绝，状态仍为 UNUSED
        assertThatThrownBy(() -> MerchantContext.runAs(MERCHANT_A, () -> tx.executeWithoutResult(status ->
                pickupCodeApi.verify(created.getCode(), LOC_A2, STAFF_A1))))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.PICKUP_LOCATION_MISMATCH);

        // 20 线程并发核销同一个核销码，严格仅成功 1 次
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger alreadyUsed = new AtomicInteger();
        AtomicInteger unexpected = new AtomicInteger();
        try {
            List<Future<?>> futures = new ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                long staffId = STAFF_A1 + i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    try {
                        if (!start.await(15, TimeUnit.SECONDS)) {
                            unexpected.incrementAndGet();
                            return;
                        }
                        MerchantContext.runAs(MERCHANT_A, () -> tx.executeWithoutResult(status ->
                                pickupCodeApi.verify(created.getCode(), LOC_A1, staffId)));
                        succeeded.incrementAndGet();
                    } catch (BizException ex) {
                        if (ex.errorCode() == FulfillmentErrorCode.PICKUP_CODE_ALREADY_USED) {
                            alreadyUsed.incrementAndGet();
                        } else {
                            unexpected.incrementAndGet();
                        }
                    } catch (Throwable t) {
                        unexpected.incrementAndGet();
                    }
                }));
            }
            assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(20, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }

        assertThat(unexpected.get()).isZero();
        assertThat(succeeded.get()).isEqualTo(1);
        assertThat(alreadyUsed.get()).isEqualTo(threads - 1);

        PickupCodeDTO verified = MerchantContext.callAs(MERCHANT_A, () -> pickupCodeApi.findByCode(created.getCode()))
                .orElseThrow();
        assertThat(verified.getStatus()).isEqualTo(PickupCodeStatus.USED);
        assertThat(verified.getVerifiedBy()).isNotNull();
        assertThat(verified.getVerifiedAt()).isNotNull();
    }

    @Test
    void voidByShopOrderIdTransitionsUnusedIsIdempotentAndDoesNotOverwriteUsed() {
        PickupCodeDTO unused = MerchantContext.callAs(MERCHANT_A, () -> pickupCodeApi.createForOrder(740_401L, LOC_A1));
        PickupCodeDTO used = MerchantContext.callAs(MERCHANT_A, () -> pickupCodeApi.createForOrder(740_402L, LOC_A1));

        MerchantContext.runAs(MERCHANT_A, () -> tx.executeWithoutResult(status ->
                pickupCodeApi.verify(used.getCode(), LOC_A1, STAFF_A1)));

        // 未核销置 VOID
        MerchantContext.runAs(MERCHANT_A, () -> pickupCodeApi.voidByShopOrderId(740_401L));
        // 重复作废与不存在单号均幂等返回
        MerchantContext.runAs(MERCHANT_A, () -> pickupCodeApi.voidByShopOrderId(740_401L));
        MerchantContext.runAs(MERCHANT_A, () -> pickupCodeApi.voidByShopOrderId(740_999L));
        // 已核销不误改
        MerchantContext.runAs(MERCHANT_A, () -> pickupCodeApi.voidByShopOrderId(740_402L));

        assertThat(MerchantContext.callAs(MERCHANT_A, () -> pickupCodeApi.findByShopOrderId(740_401L))
                .orElseThrow().getStatus()).isEqualTo(PickupCodeStatus.VOID);
        assertThat(MerchantContext.callAs(MERCHANT_A, () -> pickupCodeApi.findByShopOrderId(740_402L))
                .orElseThrow().getStatus()).isEqualTo(PickupCodeStatus.USED);

        // 作废后尝试核销报 PICKUP_CODE_VOID
        assertThatThrownBy(() -> MerchantContext.runAs(MERCHANT_A, () -> tx.executeWithoutResult(status ->
                pickupCodeApi.verify(unused.getCode(), LOC_A1, STAFF_A1))))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.PICKUP_CODE_VOID);
    }

    @Test
    void listVerifiedRecordsFiltersByLocationDateRangeAndIsolatesMerchants() {
        PickupCodeDTO a1 = MerchantContext.callAs(MERCHANT_A, () -> pickupCodeApi.createForOrder(740_501L, LOC_A1));
        PickupCodeDTO a2 = MerchantContext.callAs(MERCHANT_A, () -> pickupCodeApi.createForOrder(740_502L, LOC_A2));
        PickupCodeDTO a3Unused = MerchantContext.callAs(MERCHANT_A, () -> pickupCodeApi.createForOrder(740_503L, LOC_A1));
        PickupCodeDTO b1 = MerchantContext.callAs(MERCHANT_B, () -> pickupCodeApi.createForOrder(740_601L, LOC_B1));

        MerchantContext.runAs(MERCHANT_A, () -> tx.executeWithoutResult(status -> {
            pickupCodeApi.verify(a1.getCode(), LOC_A1, STAFF_A1);
            pickupCodeApi.verify(a2.getCode(), LOC_A2, STAFF_A1);
        }));
        MerchantContext.runAs(MERCHANT_B, () -> tx.executeWithoutResult(status ->
                pickupCodeApi.verify(b1.getCode(), LOC_B1, 888L)));

        LocalDateTime now = LocalDateTime.now(clock);
        PageResult<PickupCodeDTO> allA = MerchantContext.callAs(MERCHANT_A, () ->
                pickupCodeApi.listVerifiedRecords(PickupRecordQueryDTO.builder()
                        .verifiedFrom(now.minusHours(1))
                        .verifiedTo(now.plusHours(1))
                        .pageNo(1)
                        .pageSize(10)
                        .build()));
        assertThat(allA.total()).isEqualTo(2);
        assertThat(allA.list()).extracting(PickupCodeDTO::getShopOrderId)
                .containsExactlyInAnyOrder(740_501L, 740_502L)
                .doesNotContain(a3Unused.getShopOrderId(), 740_601L);

        PageResult<PickupCodeDTO> onlyLocA1 = MerchantContext.callAs(MERCHANT_A, () ->
                pickupCodeApi.listVerifiedRecords(PickupRecordQueryDTO.builder()
                        .locationIds(List.of(LOC_A1))
                        .verifiedFrom(now.minusHours(1))
                        .verifiedTo(now.plusHours(1))
                        .pageNo(1)
                        .pageSize(10)
                        .build()));
        assertThat(onlyLocA1.total()).isEqualTo(1);
        assertThat(onlyLocA1.list().getFirst().getShopOrderId()).isEqualTo(740_501L);

        // 商户隔离：商户 B 查不到商户 A 的核销码，也无法核销或作废
        assertThat(MerchantContext.callAs(MERCHANT_B, () -> pickupCodeApi.findByCode(a3Unused.getCode()))).isEmpty();
        assertThat(MerchantContext.callAs(MERCHANT_B, () -> pickupCodeApi.findByShopOrderId(740_503L))).isEmpty();
        MerchantContext.runAs(MERCHANT_B, () -> pickupCodeApi.voidByShopOrderId(740_503L));
        assertThat(MerchantContext.callAs(MERCHANT_A, () -> pickupCodeApi.findByShopOrderId(740_503L))
                .orElseThrow().getStatus()).isEqualTo(PickupCodeStatus.UNUSED);
    }
}
