package com.chainstore.app.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.product.api.event.SellableSkusAdded;
import com.chainstore.product.bo.ProductSyncMessageBO;
import com.chainstore.store.api.dto.ProductSyncMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** 商品复制模式：下发、更新同步、覆盖保护、强制覆盖、幂等、并发、失败重试、单店自动下发、共享模式拒绝与 C 端解析。 */
class ProductSyncTest extends ProductTestSupport {

    private static final long M = 4010L;
    private static final long B1 = 40101L;
    private static final long B2 = 40102L;

    @BeforeEach
    void setUp() {
        setUpMerchant(M, 100);
        skusAdded.events.clear();
    }

    @Test
    void distributeCreatesBranchCopiesFiresStockEventsAndCompletesTask() throws Exception {
        addBranch(M, B1, "S01", "静安店");
        addBranch(M, B2, "S02", "徐汇店");
        long cat = createCategory(M, "蛋糕", 0);
        JsonNode hq = createProduct(M, cake(cat, "海盐橘子"));
        long hqId = hq.get("id").asLong();

        // 下发目标带门店信息
        JsonNode targets = data(getAs(HQ + "/distribute-targets", owner(M)));
        assertThat(targets).hasSize(2);
        assertThat(targets.get(0).get("distributedCount").asInt()).isEqualTo(0);

        JsonNode dist = data(postJson(HQ + "/distribute", owner(M),
                Map.of("hqProductIds", List.of(hqId), "locationIds", List.of(B1, B2))));
        long taskId = dist.get("taskId").asLong();

        // 消费 outbox
        assertThat(drainSyncOutbox(M)).isEqualTo(2);

        // 任务变为 SUCCESS，2 条结果均 SYNCED
        JsonNode task = data(getAs(SYNC_TASKS + "/" + taskId, owner(M)));
        assertThat(task.get("taskType").asString()).isEqualTo("DISTRIBUTE");
        assertThat(task.get("status").asString()).isEqualTo("SUCCESS");
        assertThat(task.get("total").asInt()).isEqualTo(2);
        assertThat(task.get("success").asInt()).isEqualTo(2);
        assertThat(task.get("failed").asInt()).isEqualTo(0);
        assertThat(task.get("results")).hasSize(2);
        assertThat(task.get("results").get(0).get("syncStatus").asString()).isEqualTo("SYNCED");

        // 库存初始化事件：每家门店 2 个 SKU
        List<SellableSkusAdded> events = skusAdded.events.stream().filter(e -> e.getHqProductId().equals(hqId)).toList();
        assertThat(events).hasSize(2);
        assertThat(events.stream().flatMap(e -> e.getSkus().stream()).toList()).hasSize(4);

        // 总部列表带已下发门店数
        JsonNode list = data(getAs(HQ, owner(M)));
        assertThat(list.get("list").get(0).get("distributedCount").asInt()).isEqualTo(2);

        // 重复下发同一版本：直接计为成功，不再写 outbox 也不重复建副本
        JsonNode redisp = data(postJson(HQ + "/distribute", owner(M),
                Map.of("hqProductIds", List.of(hqId), "locationIds", List.of(B1, B2))));
        assertThat(drainSyncOutbox(M)).isZero();
        JsonNode redispTask = data(getAs(SYNC_TASKS + "/" + redisp.get("taskId").asLong(), owner(M)));
        assertThat(redispTask.get("status").asString()).isEqualTo("SUCCESS");
        assertThat(redispTask.get("success").asInt()).isEqualTo(2);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM prd_product WHERE merchant_id = ? AND source_product_id = ?")
                .params(M, hqId).query(Long.class).single()).isEqualTo(2L);
    }

    @Test
    void hqUpdatePreservesOverriddenFieldsAndForceOverwriteClearsThem() throws Exception {
        addBranch(M, B1, "S01", "静安店");
        addBranch(M, B2, "S02", "徐汇店");
        // 允许门店改标题与售价
        data(putJson(SYNC_POLICY, owner(M), Map.of("branchEditableFields", List.of("price", "status", "title"),
                "autoDistributeNew", false)));
        long cat = createCategory(M, "蛋糕", 0);
        JsonNode hq = createProduct(M, cake(cat, "原味蛋糕"));
        long hqId = hq.get("id").asLong();
        long sku6 = hq.get("skus").get(0).get("id").asLong();
        long sku8 = hq.get("skus").get(1).get("id").asLong();

        data(postJson(HQ + "/distribute", owner(M), Map.of("hqProductIds", List.of(hqId), "locationIds", List.of(B1, B2))));
        drainSyncOutbox(M);

        // 静安店改标题和 6 寸售价；徐汇店不改
        long b1CopyId = data(getAs(BRANCH + "?locationId=" + B1, owner(M))).get("list").get(0).get("id").asLong();
        long b2CopyId = data(getAs(BRANCH + "?locationId=" + B2, owner(M))).get("list").get(0).get("id").asLong();
        data(putJson(BRANCH + "/" + b1CopyId, owner(M), Map.of("title", "静安限定蛋糕",
                "skus", List.of(Map.of("hqSkuId", sku6, "price", 21800)))));

        // 总部普通修改：改标题、改 6 寸和 8 寸价、停用 8 寸、新增 10 寸
        Map<String, Object> updateBody = cake(cat, "升级版蛋糕");
        updateBody.put("skus", List.of(
                sku(sku6, Map.of("尺寸", "6寸"), 20800, 23800),
                sku(null, Map.of("尺寸", "10寸"), 35800, 39800)));
        JsonNode updated = data(putJson(HQ + "/" + hqId, owner(M), updateBody));
        assertThat(updated.get("syncTaskId").asLong()).isPositive();
        assertThat(drainSyncOutbox(M)).isEqualTo(2);

        // 静安店：标题和 6 寸售价保留门店值，8 寸已停用，10 寸已补建
        JsonNode b1After = data(getAs(BRANCH + "/" + b1CopyId, owner(M)));
        assertThat(b1After.get("title").asString()).isEqualTo("静安限定蛋糕");
        assertThat(priceByHqSku(b1After, sku6)).isEqualTo(21800L);
        assertThat(statusByHqSku(b1After, sku8)).isEqualTo("DISABLED");
        assertThat(b1After.get("skus")).hasSize(3);

        // 徐汇店：未改过，标题和 6 寸售价已同步为总部新值
        JsonNode b2After = data(getAs(BRANCH + "/" + b2CopyId, owner(M)));
        assertThat(b2After.get("title").asString()).isEqualTo("升级版蛋糕");
        assertThat(priceByHqSku(b2After, sku6)).isEqualTo(20800L);

        // 总部勾选强制覆盖：静安店被覆盖的标题和 6 寸售价全部恢复总部值
        updateBody.put("title", "总部统一蛋糕");
        updateBody.put("forceOverwrite", true);
        JsonNode forced = data(putJson(HQ + "/" + hqId, owner(M), updateBody));
        assertThat(drainSyncOutbox(M)).isEqualTo(2);
        JsonNode forceTask = data(getAs(SYNC_TASKS + "/" + forced.get("syncTaskId").asLong(), owner(M)));
        assertThat(forceTask.get("taskType").asString()).isEqualTo("FORCE_OVERWRITE");
        assertThat(forceTask.get("status").asString()).isEqualTo("SUCCESS");

        JsonNode b1Forced = data(getAs(BRANCH + "/" + b1CopyId, owner(M)));
        assertThat(b1Forced.get("title").asString()).isEqualTo("总部统一蛋糕");
        assertThat(priceByHqSku(b1Forced, sku6)).isEqualTo(20800L);
        assertThat(b1Forced.get("overriddenFields")).isEmpty();
    }

    @Test
    void manualBranchStaysPendingOnOrdinarySaveButUpdatesOnForceOverwrite() throws Exception {
        addBranch(M, B1, "S01", "直营店", ProductSyncMode.AUTO);
        addBranch(M, B2, "S02", "加盟手动店", ProductSyncMode.MANUAL);
        long cat = createCategory(M, "蛋糕", 0);
        long hqId = createProduct(M, cake(cat, "初始标题")).get("id").asLong();

        data(postJson(HQ + "/distribute", owner(M), Map.of("hqProductIds", List.of(hqId), "locationIds", List.of(B1, B2))));
        drainSyncOutbox(M);

        // 普通保存：只给 AUTO 店投递，MANUAL 店记 PENDING 不投递
        Map<String, Object> body = cake(cat, "普通更新");
        data(putJson(HQ + "/" + hqId, owner(M), body));
        assertThat(drainSyncOutbox(M)).isEqualTo(1);

        JsonNode b2List = data(getAs(BRANCH + "?locationId=" + B2, owner(M)));
        assertThat(b2List.get("list").get(0).get("title").asString()).isEqualTo("初始标题");
        assertThat(b2List.get("list").get(0).get("syncStatus").asString()).isEqualTo("PENDING");

        // 强制覆盖：MANUAL 店也会同步
        body.put("title", "强制统一");
        body.put("forceOverwrite", true);
        data(putJson(HQ + "/" + hqId, owner(M), body));
        assertThat(drainSyncOutbox(M)).isEqualTo(2);

        JsonNode b2After = data(getAs(BRANCH + "?locationId=" + B2, owner(M)));
        assertThat(b2After.get("list").get(0).get("title").asString()).isEqualTo("强制统一");
        assertThat(b2After.get("list").get(0).get("syncStatus").asString()).isEqualTo("SYNCED");
    }

    @Test
    void duplicateAndConcurrentDeliveryAreIdempotent() throws Exception {
        addBranch(M, B1, "S01", "静安店");
        long cat = createCategory(M, "蛋糕", 0);
        long hqId = createProduct(M, cake(cat, "并发蛋糕")).get("id").asLong();

        long taskId = data(postJson(HQ + "/distribute", owner(M),
                Map.of("hqProductIds", List.of(hqId), "locationIds", List.of(B1)))).get("taskId").asLong();
        String payload = jdbc.sql("SELECT payload FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ?")
                .params(M, ProductSyncMessageBO.TOPIC).query(String.class).single();
        ProductSyncMessageBO msg = syncHandler.parse(payload);

        // 4 线程同时投递同一消息
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    assertThat(go.await(5, TimeUnit.SECONDS)).isTrue();
                    return syncHandler.handle(msg, 1);
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            for (Future<Boolean> f : futures) {
                assertThat(f.get(15, TimeUnit.SECONDS)).isTrue();
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }

        // 只生成 1 份副本、2 个 SKU，任务成功数恰好为 1
        assertThat(jdbc.sql("SELECT COUNT(*) FROM prd_product WHERE merchant_id = ? AND source_product_id = ?")
                .params(M, hqId).query(Long.class).single()).isEqualTo(1L);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM prd_sku WHERE merchant_id = ? AND owner_type = 'BRANCH' AND location_id = ?")
                .params(M, B1).query(Long.class).single()).isEqualTo(2L);
        JsonNode task = data(getAs(SYNC_TASKS + "/" + taskId, owner(M)));
        assertThat(task.get("status").asString()).isEqualTo("SUCCESS");
        assertThat(task.get("success").asInt()).isEqualTo(1);
        assertThat(task.get("failed").asInt()).isEqualTo(0);
    }

    @Test
    void failedSyncRecordsReasonAfterThreeAttemptsAndCanBeRetried() throws Exception {
        addBranch(M, B1, "S01", "静安店");
        long cat = createCategory(M, "蛋糕", 0);
        long hqId = createProduct(M, cake(cat, "重试蛋糕")).get("id").asLong();

        long taskId = data(postJson(HQ + "/distribute", owner(M),
                Map.of("hqProductIds", List.of(hqId), "locationIds", List.of(B1)))).get("taskId").asLong();
        String payload = jdbc.sql("SELECT payload FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ?")
                .params(M, ProductSyncMessageBO.TOPIC).query(String.class).single();
        ProductSyncMessageBO msg = syncHandler.parse(payload);
        // 把 outbox 标记已发送，手动模拟消费者三次投递失败（把总部商品暂时改成 BRANCH 触发 PRODUCT_NOT_FOUND）
        jdbc.sql("UPDATE sys_mq_outbox SET status = 'SENT' WHERE merchant_id = ?").param(M).update();
        jdbc.sql("UPDATE prd_product SET owner_type = 'BRANCH' WHERE id = ?").param(hqId).update();

        assertThat(syncHandler.handle(msg, 1)).isFalse();
        assertThat(syncHandler.handle(msg, 2)).isFalse();
        assertThat(syncHandler.handle(msg, 3)).isTrue();

        JsonNode failedTask = data(getAs(SYNC_TASKS + "/" + taskId, owner(M)));
        assertThat(failedTask.get("status").asString()).isEqualTo("FAILED");
        assertThat(failedTask.get("failed").asInt()).isEqualTo(1);
        assertThat(failedTask.get("results").get(0).get("syncStatus").asString()).isEqualTo("FAILED");
        assertThat(failedTask.get("results").get(0).get("failReason").asString()).isEqualTo("商品不存在");

        // 恢复总部商品后调用重试接口
        jdbc.sql("UPDATE prd_product SET owner_type = 'HQ' WHERE id = ?").param(hqId).update();
        data(postJson(SYNC_TASKS + "/" + taskId + "/retry", owner(M), Map.of()));
        assertThat(drainSyncOutbox(M)).isEqualTo(1);

        JsonNode retried = data(getAs(SYNC_TASKS + "/" + taskId, owner(M)));
        assertThat(retried.get("status").asString()).isEqualTo("SUCCESS");
        assertThat(retried.get("success").asInt()).isEqualTo(1);
        assertThat(retried.get("failed").asInt()).isEqualTo(0);
        assertThat(retried.get("results").get(0).get("syncStatus").asString()).isEqualTo("SYNCED");
        assertThat(retried.get("results").get(0).get("failReason").isNull()).isTrue();
    }

    @Test
    void singleStoreAutoDistributesAndSharedModeRejectsDistribution() throws Exception {
        // 单店商户：新建商品自动下发，但手动下发接口拒绝（142007）
        useSingleStore(M);
        addBranch(M, B1, "S01", "唯一门店");
        long cat = createCategory(M, "蛋糕", 0);
        JsonNode created = createProduct(M, cake(cat, "单店蛋糕"));
        assertThat(created.get("syncTaskId").asLong()).isPositive();
        assertThat(drainSyncOutbox(M)).isEqualTo(1);
        assertThat(data(getAs(BRANCH + "?locationId=" + B1, owner(M))).get("list")).hasSize(1);

        getAs(HQ + "/distribute-targets", owner(M)).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(142007));
        postJson(HQ + "/distribute", owner(M), Map.of("hqProductIds", List.of(created.get("id").asLong()),
                "locationIds", List.of(B1))).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(142007));

        // 共享库存模式：新建不生成副本，下发接口拒绝
        useSharedInventory(M);
        JsonNode shared = createProduct(M, cake(cat, "共享蛋糕"));
        assertThat(shared.get("syncTaskId").isNull()).isTrue();
        assertThat(drainSyncOutbox(M)).isZero();
        getAs(HQ + "/distribute-targets", owner(M)).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(142007));
    }

    @Test
    void mallEndpointReflectsBranchPriceAndStatusAndRespectsHqOffShelf() throws Exception {
        addBranch(M, B1, "S01", "静安店");
        addBranch(M, B2, "S02", "徐汇店");
        long cat = createCategory(M, "蛋糕", 0);
        JsonNode hq = createProduct(M, cake(cat, "草莓蛋糕"));
        long hqId = hq.get("id").asLong();
        long sku6 = hq.get("skus").get(0).get("id").asLong();

        data(postJson(HQ + "/distribute", owner(M), Map.of("hqProductIds", List.of(hqId), "locationIds", List.of(B1, B2))));
        drainSyncOutbox(M);

        // 静安店改价，徐汇店下架
        long b1CopyId = data(getAs(BRANCH + "?locationId=" + B1, owner(M))).get("list").get(0).get("id").asLong();
        long b2CopyId = data(getAs(BRANCH + "?locationId=" + B2, owner(M))).get("list").get(0).get("id").asLong();
        data(putJson(BRANCH + "/" + b1CopyId, owner(M), Map.of("skus", List.of(Map.of("hqSkuId", sku6, "price", 22200)))));
        data(putJson(BRANCH + "/" + b2CopyId, owner(M), Map.of("status", "OFF_SHELF")));

        String code = shopCode(M);
        // C 端静安店看到改后的价格 22200；徐汇店列表为空
        JsonNode b1Detail = data(mvc.perform(get("/api/mall/v1/" + code + "/products/" + hqId).param("locationId", String.valueOf(B1))));
        assertThat(b1Detail.get("skus").get(0).get("price").asLong()).isEqualTo(22200L);
        assertThat(data(mvc.perform(get("/api/mall/v1/" + code + "/products").param("locationId", String.valueOf(B2)))).get("list")).isEmpty();

        // 总部下架后静安店也立刻不可见
        data(patchJson(HQ + "/status", owner(M), Map.of("ids", List.of(hqId), "status", "OFF_SHELF")));
        assertThat(data(mvc.perform(get("/api/mall/v1/" + code + "/products").param("locationId", String.valueOf(B1)))).get("list")).isEmpty();
    }

    private static long priceByHqSku(JsonNode branchDetail, long hqSkuId) {
        for (JsonNode sku : branchDetail.get("skus")) {
            if (sku.get("hqSkuId").asLong() == hqSkuId) {
                return sku.get("price").asLong();
            }
        }
        throw new AssertionError("SKU not found: " + hqSkuId);
    }

    private static String statusByHqSku(JsonNode branchDetail, long hqSkuId) {
        for (JsonNode sku : branchDetail.get("skus")) {
            if (sku.get("hqSkuId").asLong() == hqSkuId) {
                return sku.get("status").asString();
            }
        }
        throw new AssertionError("SKU not found: " + hqSkuId);
    }
}
