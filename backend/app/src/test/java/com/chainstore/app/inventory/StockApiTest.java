package com.chainstore.app.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.inventory.api.InventoryErrorCode;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.inventory.api.dto.StockBizType;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.inventory.api.dto.StockShortage;
import com.chainstore.product.api.SellableSkusAddedListener;
import com.chainstore.product.api.event.LocationSku;
import com.chainstore.product.api.event.SellableSkusAdded;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

/** 库存核心契约测试：StockApi、SellableSkusAddedListener、高并发不超卖、幂等与商户隔离（F6）。 */
class StockApiTest extends IntegrationTest {

    private static final long MERCHANT_A = 6101L;
    private static final long MERCHANT_B = 6102L;
    private static final long LOC_1 = 61_001L;
    private static final long LOC_2 = 61_002L;
    private static final long SKU_1 = 610_001L;
    private static final long SKU_2 = 610_002L;
    private static final long SKU_3 = 610_003L;

    @Autowired
    StockApi stockApi;
    @Autowired
    SellableSkusAddedListener sellableSkusAddedListener;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void cleanUp() {
        ensureMerchant(MERCHANT_A);
        ensureMerchant(MERCHANT_B);
        jdbc.sql("DELETE FROM inv_stock_ledger WHERE merchant_id IN (?, ?)").params(MERCHANT_A, MERCHANT_B).update();
        jdbc.sql("DELETE FROM inv_sku_stock WHERE merchant_id IN (?, ?)").params(MERCHANT_A, MERCHANT_B).update();
    }

    private void runInTx(long merchantId, Runnable action) {
        MerchantContext.runAs(merchantId, () -> tx.executeWithoutResult(status -> action.run()));
    }

    private void seedStock(long merchantId, long locationId, long skuId, int qty) {
        runInTx(merchantId, () -> stockApi.restore(
                locationId,
                List.of(new StockLine(skuId, qty)),
                StockBizType.ORDER_CANCEL_RETURN,
                "SEED-" + locationId + "-" + skuId + "-" + System.nanoTime()));
    }

    private int dbAvailable(long merchantId, long locationId, long skuId) {
        return jdbc.sql("SELECT available FROM inv_sku_stock WHERE merchant_id = ? AND location_id = ? AND sku_id = ?")
                .params(merchantId, locationId, skuId)
                .query(Integer.class)
                .single();
    }

    private long ledgerCount(long merchantId, StockBizType bizType, String bizNo) {
        return jdbc.sql("SELECT COUNT(*) FROM inv_stock_ledger WHERE merchant_id = ? AND biz_type = ? AND biz_no = ?")
                .params(merchantId, bizType.name(), bizNo)
                .query(Long.class)
                .single();
    }

    @Test
    void availableReturnsZeroForMissingSkusAndRequiresMerchantContext() {
        seedStock(MERCHANT_A, LOC_1, SKU_1, 12);

        Map<Long, Integer> result = MerchantContext.callAs(
                MERCHANT_A, () -> stockApi.available(LOC_1, List.of(SKU_1, SKU_2, SKU_1)));
        assertThat(result).containsExactlyInAnyOrderEntriesOf(Map.of(SKU_1, 12, SKU_2, 0));

        assertThat(MerchantContext.callAs(MERCHANT_A, () -> stockApi.available(LOC_1, List.of()))).isEmpty();
        assertThatThrownBy(() -> stockApi.available(LOC_1, List.of(SKU_1)))
                .hasRootCauseInstanceOf(MissingMerchantContextException.class);
    }

    @Test
    void deductRequiresMandatoryTransactionAndValidArguments() {
        assertThatThrownBy(() -> MerchantContext.runAs(
                MERCHANT_A, () -> stockApi.deduct(LOC_1, List.of(new StockLine(SKU_1, 1)), "ORD-NO-TX")))
                .isInstanceOf(IllegalTransactionStateException.class);

        assertThatThrownBy(() -> runInTx(
                MERCHANT_A, () -> stockApi.deduct(LOC_1, List.of(new StockLine(SKU_1, 0)), "ORD-BAD-QTY")))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> runInTx(
                MERCHANT_A, () -> stockApi.deduct(LOC_1, List.of(new StockLine(SKU_1, 1)), "   ")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void deductMergesDuplicateSkusAndIsIdempotent() {
        seedStock(MERCHANT_A, LOC_1, SKU_1, 20);
        seedStock(MERCHANT_A, LOC_1, SKU_2, 10);

        // 同一 SKU 两行合并扣减 2 + 3 = 5，SKU_2 扣减 4
        List<StockLine> lines = List.of(
                new StockLine(SKU_2, 4),
                new StockLine(SKU_1, 2),
                new StockLine(SKU_1, 3));

        runInTx(MERCHANT_A, () -> stockApi.deduct(LOC_1, lines, "ORD-1001"));
        assertThat(dbAvailable(MERCHANT_A, LOC_1, SKU_1)).isEqualTo(15);
        assertThat(dbAvailable(MERCHANT_A, LOC_1, SKU_2)).isEqualTo(6);
        assertThat(ledgerCount(MERCHANT_A, StockBizType.ORDER_DEDUCT, "ORD-1001")).isEqualTo(2);

        // 重复调用同一 bizNo 幂等跳过，不重复扣减
        runInTx(MERCHANT_A, () -> stockApi.deduct(LOC_1, lines, "ORD-1001"));
        assertThat(dbAvailable(MERCHANT_A, LOC_1, SKU_1)).isEqualTo(15);
        assertThat(dbAvailable(MERCHANT_A, LOC_1, SKU_2)).isEqualTo(6);
        assertThat(ledgerCount(MERCHANT_A, StockBizType.ORDER_DEDUCT, "ORD-1001")).isEqualTo(2);
    }

    @Test
    void deductRollsBackAllLinesAndReturnsSortedShortagesWhenAnySkuIsInsufficient() {
        seedStock(MERCHANT_A, LOC_1, SKU_1, 10); // 足够
        seedStock(MERCHANT_A, LOC_1, SKU_2, 2);  // 不足（需 5）
        // SKU_3 无记录（可售 0，需 1）

        List<StockLine> lines = List.of(
                new StockLine(SKU_3, 1),
                new StockLine(SKU_1, 4),
                new StockLine(SKU_2, 5));

        assertThatThrownBy(() -> runInTx(MERCHANT_A, () -> stockApi.deduct(LOC_1, lines, "ORD-SHORT")))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> {
                    BizException biz = (BizException) ex;
                    assertThat(biz.errorCode()).isEqualTo(InventoryErrorCode.STOCK_NOT_ENOUGH);
                    @SuppressWarnings("unchecked")
                    List<StockShortage> shortages = (List<StockShortage>) biz.data();
                    assertThat(shortages).containsExactly(
                            new StockShortage(SKU_2, 5, 2),
                            new StockShortage(SKU_3, 1, 0));
                });

        // SKU_1 的扣减必须整体回滚
        assertThat(dbAvailable(MERCHANT_A, LOC_1, SKU_1)).isEqualTo(10);
        assertThat(dbAvailable(MERCHANT_A, LOC_1, SKU_2)).isEqualTo(2);
        assertThat(ledgerCount(MERCHANT_A, StockBizType.ORDER_DEDUCT, "ORD-SHORT")).isZero();
    }

    @Test
    @Timeout(60)
    void concurrentDeductNeverOversells() throws Exception {
        seedStock(MERCHANT_A, LOC_1, SKU_1, 20);

        int threads = 20;
        int qtyPerOrder = 3; // 20 / 3 = 最多 6 笔成功，余 2
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger shortages = new AtomicInteger();

        try {
            List<Future<?>> futures = new ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                final String bizNo = "ORD-CONC-" + i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    try {
                        runInTx(MERCHANT_A, () -> stockApi.deduct(LOC_1, List.of(new StockLine(SKU_1, qtyPerOrder)), bizNo));
                        succeeded.incrementAndGet();
                    } catch (BizException e) {
                        assertThat(e.errorCode()).isEqualTo(InventoryErrorCode.STOCK_NOT_ENOUGH);
                        shortages.incrementAndGet();
                    }
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }

        assertThat(succeeded.get()).isEqualTo(6);
        assertThat(shortages.get()).isEqualTo(14);
        assertThat(dbAvailable(MERCHANT_A, LOC_1, SKU_1)).isEqualTo(2);
        long deductedLedgers = jdbc.sql(
                        "SELECT COUNT(*) FROM inv_stock_ledger WHERE merchant_id = ? AND biz_type = 'ORDER_DEDUCT'")
                .param(MERCHANT_A).query(Long.class).single();
        assertThat(deductedLedgers).isEqualTo(6);
    }

    @Test
    void restoreCreatesMissingRowIsIdempotentAndRejectsInvalidBizType() {
        runInTx(MERCHANT_A, () -> stockApi.restore(
                LOC_1, List.of(new StockLine(SKU_1, 7)), StockBizType.REFUND_RETURN, "AF-2001"));
        assertThat(dbAvailable(MERCHANT_A, LOC_1, SKU_1)).isEqualTo(7);

        // 幂等重复调用
        runInTx(MERCHANT_A, () -> stockApi.restore(
                LOC_1, List.of(new StockLine(SKU_1, 7)), StockBizType.REFUND_RETURN, "AF-2001"));
        assertThat(dbAvailable(MERCHANT_A, LOC_1, SKU_1)).isEqualTo(7);
        assertThat(ledgerCount(MERCHANT_A, StockBizType.REFUND_RETURN, "AF-2001")).isEqualTo(1);

        // 非法 bizType 抛 IllegalArgumentException
        assertThatThrownBy(() -> runInTx(MERCHANT_A, () -> stockApi.restore(
                LOC_1, List.of(new StockLine(SKU_1, 1)), StockBizType.MANUAL_IN, "BAD-TYPE")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void initZeroAndSellableSkusAddedListenerDoNotResetExistingStock() {
        seedStock(MERCHANT_A, LOC_1, SKU_1, 15);

        SellableSkusAdded event = SellableSkusAdded.builder()
                .hqProductId(9001L)
                .skus(List.of(
                        new LocationSku(LOC_1, 9001L, SKU_1), // 已有 15，不能重置为 0
                        new LocationSku(LOC_1, 9002L, SKU_2), // 新建 0
                        new LocationSku(LOC_2, 9003L, SKU_3))) // 另一库存点新建 0
                .build();

        runInTx(MERCHANT_A, () -> sellableSkusAddedListener.onSellableSkusAdded(event));

        assertThat(dbAvailable(MERCHANT_A, LOC_1, SKU_1)).isEqualTo(15);
        assertThat(dbAvailable(MERCHANT_A, LOC_1, SKU_2)).isEqualTo(0);
        assertThat(dbAvailable(MERCHANT_A, LOC_2, SKU_3)).isEqualTo(0);
        // initZero 不写流水（仅有一条 seed 流水）
        long totalLedgers = jdbc.sql("SELECT COUNT(*) FROM inv_stock_ledger WHERE merchant_id = ?")
                .param(MERCHANT_A).query(Long.class).single();
        assertThat(totalLedgers).isEqualTo(1);
    }

    @Test
    void stockApiIsStrictlyIsolatedByMerchant() {
        seedStock(MERCHANT_A, LOC_1, SKU_1, 30);
        seedStock(MERCHANT_B, LOC_1, SKU_1, 5);

        assertThat(MerchantContext.callAs(MERCHANT_A, () -> stockApi.available(LOC_1, List.of(SKU_1))))
                .containsEntry(SKU_1, 30);
        assertThat(MerchantContext.callAs(MERCHANT_B, () -> stockApi.available(LOC_1, List.of(SKU_1))))
                .containsEntry(SKU_1, 5);

        // 商户 B 扣减 10 失败（不会扣到商户 A 的 30）
        assertThatThrownBy(() -> runInTx(MERCHANT_B, () -> stockApi.deduct(
                LOC_1, List.of(new StockLine(SKU_1, 10)), "ORD-B-1")))
                .isInstanceOf(BizException.class);
        assertThat(dbAvailable(MERCHANT_A, LOC_1, SKU_1)).isEqualTo(30);
        assertThat(dbAvailable(MERCHANT_B, LOC_1, SKU_1)).isEqualTo(5);
    }
}
