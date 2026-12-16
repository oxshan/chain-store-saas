package com.chainstore.order.service.impl;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.ChainStoreApplication;
import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@ContextConfiguration(classes = ChainStoreApplication.class)
class ItemSnapshotStoreIntegrationTest extends IntegrationTest {

    @Autowired
    ItemSnapshotStore store;
    @Autowired
    ItemSnapshotMapper snapshots;
    @Autowired
    PlatformTransactionManager transactions;
    @Autowired
    JsonMapper json;

    private ItemSnapshot item(long price) {
        return ItemSnapshot.builder()
                .title("海盐蛋糕").imageKey("cake.png")
                .specText("6寸 / 海盐").spec(Map.of("尺寸", "6寸", "口味", "海盐"))
                .options(List.of(new ItemSnapshotOption(11L, "生日牌", "TEXT", " 生日快乐 🎂 ")))
                .originalPrice(15_900L).price(price).sevenDayReturn(true).presaleLeadMinutes(240)
                .detail(json.createObjectNode().put("weight", 500).putNull("caption")).build();
    }

    private long save(long merchantId, ItemSnapshot item) {
        return MerchantContext.callAs(merchantId, () ->
                new TransactionTemplate(transactions).execute(status -> store.getOrCreate(item)));
    }

    @Test
    void persistsCanonicalFieldsAndReusesOnlyMatchingContentWithoutRewriting() {
        long merchantId = 116701L;
        ItemSnapshot original = item(12_900L);
        long id = save(merchantId, original);
        MerchantContext.runAs(merchantId, () -> {
            var row = snapshots.selectById(id);
            assertThat(row.getMerchantId()).isEqualTo(merchantId);
            assertThat(row.getMd5()).isEqualTo(original.getMd5());
            assertThat(row.getTitle()).isEqualTo(original.getTitle());
            assertThat(row.getImageKey()).isEqualTo(original.getImageKey());
            assertThat(row.getSpecText()).isEqualTo(original.getSpecText());
            assertThat(json.readTree(row.getSpecJson())).isEqualTo(json.readTree(original.getSpecJson()));
            assertThat(json.readTree(row.getOptionsJson())).isEqualTo(json.readTree(original.getOptionsJson()));
            assertThat(row.getOriginalPrice()).isEqualTo(original.getOriginalPrice());
            assertThat(row.getPrice()).isEqualTo(original.getPrice());
            assertThat(row.getSevenDayReturn()).isEqualTo(original.isSevenDayReturn());
            assertThat(row.getPresaleLeadMinutes()).isEqualTo(original.getPresaleLeadMinutes());
            assertThat(json.readTree(row.getDetail())).isEqualTo(json.readTree(original.getDetail()));

            assertThat(save(merchantId, item(12_900L))).isEqualTo(id);
            long changedId = save(merchantId, item(12_901L));
            assertThat(changedId).isNotEqualTo(id);
            assertThat(snapshots.selectById(changedId).getPrice()).isEqualTo(12_901L);
            assertThat(snapshots.selectById(id)).usingRecursiveComparison().isEqualTo(row);
            assertThat(snapshots.selectCount(null)).isEqualTo(2L);
        });
    }

    @Test
    void identicalContentIsIsolatedAndForeignRowsCannotBeReadUpdatedOrDeleted() {
        ItemSnapshot snapshot = item(11_000L);
        long firstId = save(116702L, snapshot);
        long secondId = save(116703L, snapshot);
        assertThat(secondId).isNotEqualTo(firstId);
        MerchantContext.runAs(116703L, () -> {
            assertThat(snapshots.selectById(firstId)).isNull();
            assertThat(snapshots.selectByMd5(snapshot.getMd5()).getId()).isEqualTo(secondId);
            var change = new com.chainstore.order.model.ItemSnapshot();
            change.setId(firstId);
            change.setPrice(0L);
            assertThat(snapshots.updateById(change)).isZero();
            assertThat(snapshots.deleteById(firstId)).isZero();
        });
        MerchantContext.runAs(116702L, () -> {
            var row = snapshots.selectByMd5(snapshot.getMd5());
            assertThat(row.getId()).isEqualTo(firstId);
            assertThat(row.getPrice()).isEqualTo(11_000L);
            assertThat(snapshots.selectById(secondId)).isNull();
        });
    }

    @Test
    void requiresBothMerchantAndOuterTransaction() {
        ItemSnapshot snapshot = item(10_000L);
        assertThatThrownBy(() -> new TransactionTemplate(transactions)
                .executeWithoutResult(status -> store.getOrCreate(snapshot)))
                .isInstanceOf(MissingMerchantContextException.class);
        assertThatThrownBy(() -> MerchantContext.runAs(116704L, () -> store.getOrCreate(snapshot)))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void rollingBackOrderAlsoRemovesSnapshot() {
        MerchantContext.runAs(116705L, () -> {
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                long id = store.getOrCreate(item(0L));
                assertThat(snapshots.selectById(id).getPrice()).isZero();
                status.setRollbackOnly();
            });
            assertThat(snapshots.selectCount(null)).isZero();
        });
    }

    @Test
    @Timeout(30)
    void staleRepeatableReadReusesConcurrentFirstInsertAfterUniqueConflict() throws InterruptedException {
        long merchantId = 116706L;
        ItemSnapshot snapshot = item(12_800L);
        TransactionTemplate reader = new TransactionTemplate(transactions);
        reader.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        reader.setTimeout(15);
        ExecutorService writer = Executors.newSingleThreadExecutor();
        try {
            MerchantContext.runAs(merchantId, () -> {
                Long reusedId = reader.execute(status -> {
                    assertThat(snapshots.selectCount(null)).isZero();
                    long committedId = CompletableFuture.supplyAsync(() -> save(merchantId, snapshot), writer)
                            .orTimeout(10, SECONDS).join();
                    assertThat(snapshots.selectById(committedId)).isNull();
                    long id = store.getOrCreate(snapshot);
                    assertThat(id).isEqualTo(committedId);
                    return id;
                });
                assertThat(snapshots.selectCount(null)).isOne();
                assertThat(snapshots.selectByMd5(snapshot.getMd5()).getId()).isEqualTo(reusedId);
            });
        } finally {
            writer.shutdownNow();
            assertThat(writer.awaitTermination(5, SECONDS)).isTrue();
        }
    }
}
