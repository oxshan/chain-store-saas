package com.chainstore.app.product;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.product.api.SellableSkusAddedListener;
import com.chainstore.product.api.event.SellableSkusAdded;
import com.chainstore.product.bo.ProductSyncMessageBO;
import com.chainstore.product.mq.ProductSyncMessageHandler;
import com.chainstore.store.api.BranchApi;
import com.chainstore.store.api.StoreErrorCode;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.BranchInfo;
import com.chainstore.store.api.dto.BranchNode;
import com.chainstore.store.api.dto.BranchStatus;
import com.chainstore.store.api.dto.LocationInfo;
import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import com.chainstore.store.api.dto.ProductSyncMode;
import com.chainstore.store.api.dto.RelationType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 商品集成测试的公共部分：测试商户的套餐、库存模式、请求辅助方法，以及门店模块（F3 尚未实现）和库存模块（F6）扩展点的测试替身。
 */
@Import(ProductTestSupport.Config.class)
abstract class ProductTestSupport extends IntegrationTest {

    static final String HQ = "/api/merchant/v1/hq-products";
    static final String CATEGORIES = "/api/merchant/v1/categories";
    static final String BRANCH = "/api/merchant/v1/branch-products";
    static final String SYNC_POLICY = "/api/merchant/v1/sync-policy";
    static final String SYNC_TASKS = "/api/merchant/v1/sync-tasks";

    /** 门店总分关系的测试替身（F3 尚未实现 BranchApi）。按商户登记分店。 */
    static final class StubBranchApi implements BranchApi {

        final Map<Long, List<BranchInfo>> byMerchant = new ConcurrentHashMap<>();

        void add(long merchantId, long branchId, String code, String name, ProductSyncMode mode) {
            byMerchant.computeIfAbsent(merchantId, k -> new CopyOnWriteArrayList<>()).add(BranchInfo.builder()
                    .branchId(branchId)
                    .parentId(0L)
                    .code(code)
                    .name(name)
                    .locationType(LocationType.STORE)
                    .locationStatus(LocationStatus.ACTIVE)
                    .relationType(RelationType.DIRECT)
                    .productSyncMode(mode)
                    .status(BranchStatus.ACTIVE)
                    .build());
        }

        void clear(long merchantId) {
            byMerchant.remove(merchantId);
        }

        @Override
        public List<BranchNode> tree() {
            return List.of();
        }

        @Override
        public List<BranchInfo> listActiveBranches() {
            return List.copyOf(byMerchant.getOrDefault(MerchantContext.require(), List.of()));
        }
    }

    /** 门店模块的测试替身：覆盖 F3 尚未实现的方法（总部仓、门店权限、分店名称），其余委托给真实 bean。 */
    static final class StubStoreLocationApi implements StoreLocationApi {

        private final StoreLocationApi delegate;
        private final StubBranchApi branches;
        final Map<Long, Long> hqWarehouses = new ConcurrentHashMap<>();

        StubStoreLocationApi(StoreLocationApi delegate, StubBranchApi branches) {
            this.delegate = delegate;
            this.branches = branches;
        }

        @Override
        public Optional<LocationInfo> hqWarehouse() {
            Long id = hqWarehouses.get(MerchantContext.require());
            return id == null ? Optional.empty() : Optional.of(LocationInfo.builder().id(id).type(LocationType.WAREHOUSE)
                    .name("总部仓").code("W001").pickupEnabled(false).status(LocationStatus.ACTIVE).hqWarehouse(true).build());
        }

        @Override
        public LocationInfo get(long locationId) {
            return findBranch(locationId).orElseThrow(() -> new BizException(StoreErrorCode.LOCATION_NOT_FOUND));
        }

        @Override
        public List<LocationInfo> findByIds(Collection<Long> ids) {
            List<LocationInfo> result = new ArrayList<>(delegate.findByIds(ids));
            List<Long> found = result.stream().map(LocationInfo::getId).toList();
            for (BranchInfo b : branches.listActiveBranches()) {
                if (ids.contains(b.getBranchId()) && !found.contains(b.getBranchId())) {
                    result.add(toLocation(b));
                }
            }
            return result;
        }

        @Override
        public List<LocationInfo> listAll() {
            return delegate.listAll();
        }

        @Override
        public List<LocationInfo> listActive(LocationType type) {
            return delegate.listActive(type);
        }

        @Override
        public LocationInfo stockLocation(long storeId) {
            return delegate.stockLocation(storeId);
        }

        @Override
        public LocationInfo requireAccessible(long locationId) {
            LocationInfo info = findBranch(locationId)
                    .orElseThrow(() -> new BizException(StoreErrorCode.LOCATION_NOT_FOUND));
            StaffAccess access = StaffContext.current().orElse(null);
            if (access != null && !access.canAccessLocation(locationId)) {
                throw new BizException(CommonErrorCode.FORBIDDEN);
            }
            return info;
        }

        private Optional<LocationInfo> findBranch(long locationId) {
            return branches.listActiveBranches().stream()
                    .filter(b -> b.getBranchId() == locationId)
                    .findFirst()
                    .map(StubStoreLocationApi::toLocation);
        }

        private static LocationInfo toLocation(BranchInfo b) {
            return LocationInfo.builder()
                    .id(b.getBranchId())
                    .type(LocationType.STORE)
                    .name(b.getName())
                    .code(b.getCode())
                    .pickupEnabled(true)
                    .status(LocationStatus.ACTIVE)
                    .hqWarehouse(false)
                    .build();
        }
    }

    /** 库存模块扩展点的测试替身：记录收到的事件。 */
    static final class RecordingSkusAddedListener implements SellableSkusAddedListener {

        final List<SellableSkusAdded> events = new CopyOnWriteArrayList<>();

        @Override
        public void onSellableSkusAdded(SellableSkusAdded event) {
            events.add(event);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        StubBranchApi stubBranchApi() {
            return new StubBranchApi();
        }

        @Bean
        @Primary
        StubStoreLocationApi stubStoreLocationApi(@Qualifier("storeLocationApiImpl") StoreLocationApi delegate,
                StubBranchApi branches) {
            return new StubStoreLocationApi(delegate, branches);
        }

        @Bean
        RecordingSkusAddedListener recordingSkusAddedListener() {
            return new RecordingSkusAddedListener();
        }
    }

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @Autowired
    StubBranchApi branchApi;
    @Autowired
    StubStoreLocationApi storeLocations;
    @Autowired
    RecordingSkusAddedListener skusAdded;
    @Autowired
    ProductSyncMessageHandler syncHandler;

    /** 建测试商户（连锁 + 独立库存）并给一个商品上限为 maxProducts 的套餐，清掉它的商品数据。 */
    void setUpMerchant(long merchantId, int maxProducts) {
        ensureMerchant(merchantId);
        long planId = merchantId * 100;
        jdbc.sql("DELETE FROM plat_plan WHERE id = ?").param(planId).update();
        jdbc.sql("INSERT INTO plat_plan (id, name, max_stores, max_products, status, created_at, updated_at) "
                + "VALUES (?, '测试套餐', 10, ?, 'ACTIVE', NOW(3), NOW(3))").params(planId, maxProducts).update();
        jdbc.sql("UPDATE plat_merchant SET plan_id = ?, business_mode = 'CHAIN', inventory_mode = 'PER_STORE' WHERE id = ?")
                .params(planId, merchantId).update();
        for (String table : List.of("prd_product_relation", "prd_sync_policy", "prd_sync_task",
                "prd_option", "prd_sku", "prd_product", "prd_category")) {
            jdbc.sql("DELETE FROM " + table + " WHERE merchant_id = ?").param(merchantId).update();
        }
        jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id = ?").param(merchantId).update();
        jdbc.sql("DELETE FROM sys_audit_log WHERE merchant_id = ?").param(merchantId).update();
        jdbc.sql("DELETE FROM auth_staff_location_relation WHERE merchant_id = ?").param(merchantId).update();
        storeLocations.hqWarehouses.remove(merchantId);
        branchApi.clear(merchantId);
    }

    void useSharedInventory(long merchantId) {
        jdbc.sql("UPDATE plat_merchant SET business_mode = 'CHAIN', inventory_mode = 'SHARED' WHERE id = ?").param(merchantId).update();
    }

    void useSingleStore(long merchantId) {
        jdbc.sql("UPDATE plat_merchant SET business_mode = 'SINGLE', inventory_mode = 'PER_STORE' WHERE id = ?").param(merchantId).update();
    }

    void addBranch(long merchantId, long branchId, String code, String name) {
        addBranch(merchantId, branchId, code, name, ProductSyncMode.AUTO);
    }

    void addBranch(long merchantId, long branchId, String code, String name, ProductSyncMode mode) {
        branchApi.add(merchantId, branchId, code, name, mode);
    }

    /** 给某角色的固定测试员工分配门店（测店长仅限本店）。 */
    void assignStaffLocation(long merchantId, String role, long locationId) {
        long staffId = ensureStaff(merchantId, role);
        jdbc.sql("""
                INSERT IGNORE INTO auth_staff_location_relation (id, merchant_id, staff_id, location_id, created_at)
                VALUES (?, ?, ?, ?, NOW(3))
                """).params(staffId * 1000 + (locationId % 1000), merchantId, staffId, locationId).update();
    }

    /** 把该商户待投递的 product-sync outbox 消息全部交给同步处理器消费，返回消费条数。 */
    int drainSyncOutbox(long merchantId) {
        List<Map<String, Object>> rows = jdbc.sql("""
                SELECT id, payload FROM sys_mq_outbox
                WHERE merchant_id = ? AND topic = ? AND status = 'PENDING'
                ORDER BY id
                """).params(merchantId, ProductSyncMessageBO.TOPIC).query().listOfRows();
        for (Map<String, Object> row : rows) {
            long id = ((Number) row.get("id")).longValue();
            ProductSyncMessageBO msg = syncHandler.parse(row.get("payload").toString());
            boolean done = syncHandler.handle(msg, 1);
            if (done) {
                jdbc.sql("UPDATE sys_mq_outbox SET status = 'SENT' WHERE id = ?").param(id).update();
            }
        }
        return rows.size();
    }

    String owner(long merchantId) {
        return merchantToken(merchantId);
    }

    String withRole(long merchantId, String role) {
        return merchantToken(merchantId, role);
    }

    ResultActions getAs(String url, String token) throws Exception {
        return mvc.perform(get(url).header("Authorization", token));
    }

    ResultActions postJson(String url, String token, Object body) throws Exception {
        return mvc.perform(post(url).header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(toJson(body)));
    }

    ResultActions putJson(String url, String token, Object body) throws Exception {
        return mvc.perform(put(url).header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(toJson(body)));
    }

    ResultActions patchJson(String url, String token, Object body) throws Exception {
        return mvc.perform(patch(url).header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(toJson(body)));
    }

    private String toJson(Object body) {
        return body instanceof String s ? s : json.writeValueAsString(body);
    }

    JsonNode data(ResultActions actions) throws Exception {
        MvcResult result = actions.andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0)).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("data");
    }

    long createCategory(long merchantId, String name, long parentId) throws Exception {
        return data(postJson(CATEGORIES, owner(merchantId), Map.of("name", name, "parentId", parentId))).get("id").asLong();
    }

    /** 一个仅自提、两个规格（6 寸 / 8 寸）、带一个必选加购项的蛋糕。 */
    Map<String, Object> cake(long categoryId, String title) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categoryId", categoryId);
        body.put("title", title);
        body.put("subtitle", "法国动物奶油");
        body.put("detailHtml", "<p>新鲜现做</p>");
        body.put("fulfillmentType", "PICKUP_ONLY");
        body.put("presaleLeadMinutes", 240);
        body.put("sevenDayReturn", false);
        body.put("skus", new ArrayList<>(List.of(
                sku(null, Map.of("尺寸", "6寸"), 19800, 23800),
                sku(null, Map.of("尺寸", "8寸"), 26800, 31800))));
        body.put("options", new ArrayList<>(List.of(Map.of("name", "蜡烛", "type", "SELECT", "required", true,
                "choices", List.of("不要", "数字蜡烛")))));
        return body;
    }

    static Map<String, Object> sku(Long id, Map<String, String> spec, long price, long originalPrice) {
        Map<String, Object> sku = new LinkedHashMap<>();
        if (id != null) {
            sku.put("id", id);
        }
        sku.put("spec", new LinkedHashMap<>(spec));
        sku.put("price", price);
        sku.put("originalPrice", originalPrice);
        return sku;
    }

    JsonNode createProduct(long merchantId, Map<String, Object> body) throws Exception {
        return data(postJson(HQ, owner(merchantId), body));
    }

    /**
     * 直接在库里给总部商品建一个门店副本（下发功能在复制模式 PR 里实现，这里只为验证按门店解析）。
     *
     * @return 副本商品 ID
     */
    long insertBranchCopy(long merchantId, long hqProductId, long locationId, String status, long priceDelta) {
        long copyId = copyIdOf(hqProductId, locationId);
        jdbc.sql("""
                INSERT INTO prd_product (id, merchant_id, owner_type, location_id, source_product_id, category_id, title, subtitle,
                    main_image_key, image_keys, detail_html, fulfillment_type, presale_lead_minutes, seven_day_return,
                    freight_template_id, status, sort, content_version, created_at, updated_at)
                SELECT ?, merchant_id, 'BRANCH', ?, id, category_id, title, subtitle, main_image_key, image_keys, detail_html,
                    fulfillment_type, presale_lead_minutes, seven_day_return, freight_template_id, ?, sort, content_version,
                    NOW(3), NOW(3)
                FROM prd_product WHERE id = ? AND merchant_id = ?
                """).params(copyId, locationId, status, hqProductId, merchantId).update();
        jdbc.sql("""
                INSERT INTO prd_sku (id, merchant_id, product_id, owner_type, location_id, source_sku_id, spec_json, spec_text,
                    sku_code, original_price, price, weight_grams, status, created_at, updated_at)
                SELECT id * 10 + ?, merchant_id, ?, 'BRANCH', ?, id, spec_json, spec_text, sku_code, original_price, price + ?,
                    weight_grams, status, NOW(3), NOW(3)
                FROM prd_sku WHERE product_id = ? AND merchant_id = ?
                """).params(locationId % 10, copyId, locationId, priceDelta, hqProductId, merchantId).update();
        jdbc.sql("""
                INSERT INTO prd_option (id, merchant_id, product_id, name, type, required, choices, source_option_id,
                    created_at, updated_at)
                SELECT id * 10 + ?, merchant_id, ?, name, type, required, choices, id, NOW(3), NOW(3)
                FROM prd_option WHERE product_id = ? AND merchant_id = ?
                """).params(locationId % 10, copyId, hqProductId, merchantId).update();
        return copyId;
    }

    /** 测试副本（商品、SKU、加购项）的 ID：总部 ID × 10 + 门店 ID 个位，同一门店不会撞上别的行。 */
    static long copyIdOf(long hqId, long locationId) {
        return hqId * 10 + locationId % 10;
    }
}
