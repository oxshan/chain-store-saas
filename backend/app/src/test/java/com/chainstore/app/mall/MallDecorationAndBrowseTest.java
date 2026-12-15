package com.chainstore.app.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.inventory.api.dto.StockBizType;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.product.api.ProductQueryApi;
import com.chainstore.product.api.dto.CategoryNode;
import com.chainstore.product.api.dto.FulfillmentType;
import com.chainstore.product.api.dto.OptionType;
import com.chainstore.product.api.dto.ProductCard;
import com.chainstore.product.api.dto.ProductDetail;
import com.chainstore.product.api.dto.ProductOption;
import com.chainstore.product.api.dto.SellableSku;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * F10 店铺装修与 C 端浏览集成测试：
 * <ul>
 *   <li>商户后台装修读取、保存发布、非法链接/跨商户图片拒绝、RBAC（店长 403）</li>
 *   <li>商户隔离（商户 A 的装修对商户 B 不可见、不可改；C 端按 shopCode 隔离）</li>
 *   <li>停用商户 111001、不存在店铺 113001</li>
 *   <li>C 端门店距离排序、城市/关键词筛选、高德地图外链</li>
 *   <li>C 端首页聚合、分类、商品列表与详情（含库存路由、soldOut 与提前预订提示）</li>
 * </ul>
 */
@Timeout(30)
@Import(MallDecorationAndBrowseTest.StubCatalogConfig.class)
class MallDecorationAndBrowseTest extends IntegrationTest {

    private static final long MERCHANT_A = 9101L;
    private static final long MERCHANT_B = 9102L;
    private static final long MERCHANT_SUSPENDED = 9103L;

    private static final long STORE_A_NEAR = 910101L;
    private static final long STORE_A_FAR = 910102L;
    private static final long STORE_A_NO_COORD = 910103L;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void setUp() {
        ensureMerchantWithSettings(MERCHANT_A, "ACTIVE", true, true);
        ensureMerchantWithSettings(MERCHANT_B, "ACTIVE", true, false);
        ensureMerchantWithSettings(MERCHANT_SUSPENDED, "SUSPENDED", true, true);

        jdbc.sql("DELETE FROM mall_home_config WHERE merchant_id IN (?, ?, ?)")
                .params(MERCHANT_A, MERCHANT_B, MERCHANT_SUSPENDED).update();
        jdbc.sql("DELETE FROM store_location WHERE merchant_id IN (?, ?, ?)")
                .params(MERCHANT_A, MERCHANT_B, MERCHANT_SUSPENDED).update();

        insertStore(STORE_A_NEAR, MERCHANT_A, "S02", "静安寺烘焙坊", true, "310100",
                "上海市静安区愚园路188号", "31.2240000", "121.4460000");
        insertStore(STORE_A_FAR, MERCHANT_A, "S01", "徐家汇港汇店", true, "310100",
                "上海市徐汇区虹桥路1号", "31.1950000", "121.4370000");
        insertStore(STORE_A_NO_COORD, MERCHANT_A, "S03", "杭州西湖店", true, "330100",
                "杭州市上城区延安路100号", null, null);
    }

    private void ensureMerchantWithSettings(long merchantId, String status, boolean expressEnabled, boolean pickupEnabled) {
        ensureMerchant(merchantId);
        jdbc.sql("""
                UPDATE plat_merchant
                SET status = ?, express_enabled = ?, pickup_enabled = ?,
                    business_mode = 'CHAIN', inventory_mode = 'PER_STORE',
                    plan_expire_at = '2099-12-31 23:59:59'
                WHERE id = ?
                """).params(status, expressEnabled, pickupEnabled, merchantId).update();
        jdbc.sql("""
                INSERT IGNORE INTO plat_merchant_setting
                    (merchant_id, unpaid_cancel_minutes, auto_confirm_days, points_earn_per_yuan, points_per_yuan,
                     points_max_deduct_ratio, after_sale_days, pickup_overdue_days, signed_auto_confirm_days,
                     created_at, updated_at)
                VALUES (?, 15, 7, 1, 100, 50, 7, 0, 3, NOW(3), NOW(3))
                """).param(merchantId).update();
    }

    private void insertStore(
            long id, long merchantId, String code, String name, boolean pickupEnabled,
            String cityCode, String address, String lat, String lng) {
        jdbc.sql("""
                INSERT INTO store_location
                    (id, merchant_id, type, name, code, pickup_enabled, status, is_hq_warehouse,
                     city_code, address, lat, lng, phone, business_hours, created_at, updated_at, deleted)
                VALUES (?, ?, 'STORE', ?, ?, ?, 'ACTIVE', 0, ?, ?, ?, ?, '021-88886666',
                        '[{"weekday":1,"open":"09:00","close":"21:30"}]', NOW(3), NOW(3), 0)
                """).params(id, merchantId, name, code, pickupEnabled, cityCode, address, lat, lng).update();
    }

    @Test
    void merchantDecorationCrudValidationRbacAndIsolation() throws Exception {
        String ownerA = merchantToken(MERCHANT_A, "OWNER");
        String managerA = merchantToken(MERCHANT_A, "STORE_MANAGER");
        String clerkA = merchantToken(MERCHANT_A, "CLERK");
        String ownerB = merchantToken(MERCHANT_B, "OWNER");

        // 1. 初始为空配置，publishedAt 为 null
        mvc.perform(get("/api/merchant/v1/decoration/home").header("Authorization", ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.banners").isEmpty())
                .andExpect(jsonPath("$.data.publishedAt").isEmpty());

        // 2. 店长可读但不能写（403）；店员读写均 403
        mvc.perform(get("/api/merchant/v1/decoration/home").header("Authorization", managerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(put("/api/merchant/v1/decoration/home")
                        .header("Authorization", managerA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notice\":\"越权修改\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(101002));
        mvc.perform(get("/api/merchant/v1/decoration/home").header("Authorization", clerkA))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(101002));

        // 3. 非法链接（javascript:）与跨商户图片 key 被拒绝
        mvc.perform(put("/api/merchant/v1/decoration/home")
                        .header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "banners": [{
                                    "imageKey": "merchants/9101/decoration/b1.png",
                                    "link": {"type": "URL", "url": "javascript:alert(1)"}
                                  }]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(210004));

        mvc.perform(put("/api/merchant/v1/decoration/home")
                        .header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "banners": [{
                                    "imageKey": "merchants/9102/decoration/stolen.png",
                                    "link": {"type": "NONE"}
                                  }]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(210005));

        // 4. 商户 A 保存并发布成功
        mvc.perform(put("/api/merchant/v1/decoration/home")
                        .header("Authorization", ownerA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "banners": [{
                                    "imageKey": "merchants/9101/decoration/winter.png",
                                    "title": "冬日烘焙季",
                                    "subtitle": "满 200 减 20",
                                    "link": {"type": "PRODUCT", "id": "5001"}
                                  }],
                                  "categoryEntries": [{
                                    "categoryId": "101",
                                    "name": "生日蛋糕",
                                    "iconKey": "merchants/9101/decoration/cake.png"
                                  }],
                                  "notice": "现裱蛋糕需提前 4 小时预订",
                                  "productGroups": [{
                                    "title": "本店热卖",
                                    "hqProductIds": ["5001", "5002"]
                                  }]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.notice").value("现裱蛋糕需提前 4 小时预订"))
                .andExpect(jsonPath("$.data.banners[0].title").value("冬日烘焙季"))
                .andExpect(jsonPath("$.data.publishedAt").isNotEmpty());

        // 5. 商户隔离：商户 B 读不到商户 A 的装修配置
        mvc.perform(get("/api/merchant/v1/decoration/home").header("Authorization", ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.notice").isEmpty())
                .andExpect(jsonPath("$.data.banners").isEmpty())
                .andExpect(jsonPath("$.data.publishedAt").isEmpty());

        // 商户 B 写入自己的装修，不影响商户 A
        mvc.perform(put("/api/merchant/v1/decoration/home")
                        .header("Authorization", ownerB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notice\":\"商户 B 专属公告\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/merchant/v1/decoration/home").header("Authorization", ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.notice").value("现裱蛋糕需提前 4 小时预订"));
    }

    @Test
    void mallBrowseEndpointsVerifyShopStatusDistanceSortingAndCatalogStock() throws Exception {
        String codeA = shopCode(MERCHANT_A);
        String codeSuspended = shopCode(MERCHANT_SUSPENDED);

        // 先为商户 A 发布首页装修
        mvc.perform(put("/api/merchant/v1/decoration/home")
                        .header("Authorization", merchantToken(MERCHANT_A, "OWNER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "banners": [{
                                    "imageKey": "https://cdn.example.com/hero.jpg",
                                    "title": "柑橘伯爵鲜奶蛋糕",
                                    "link": {"type": "PRODUCT", "id": "5001"}
                                  }],
                                  "categoryEntries": [{"categoryId": "101", "name": "生日蛋糕"}],
                                  "notice": "全店满 200 减 20",
                                  "productGroups": [{"title": "本店热卖", "hqProductIds": ["5001", "5002"]}]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // 停用商户返回 111001，不存在店铺返回 113001
        mvc.perform(get("/api/mall/v1/" + codeSuspended + "/home"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(111001));
        mvc.perform(get("/api/mall/v1/not-exist-shop/home"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(113001));

        // 店铺摘要
        mvc.perform(get("/api/mall/v1/" + codeA + "/shop/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.shopCode").value(codeA))
                .andExpect(jsonPath("$.data.notice").value("全店满 200 减 20"))
                .andExpect(jsonPath("$.data.requireStoreSelection").value(true))
                .andExpect(jsonPath("$.data.hideStoreSelector").value(false));

        // 门店列表：带经纬度按距离升序，无坐标排最后，且返回高德地图外链
        mvc.perform(get("/api/mall/v1/" + codeA + "/stores")
                        .param("lat", "31.2230")
                        .param("lng", "121.4450"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].id").value(String.valueOf(STORE_A_NEAR)))
                .andExpect(jsonPath("$.data[0].amapUri").value(org.hamcrest.Matchers.startsWith("https://uri.amap.com/marker")))
                .andExpect(jsonPath("$.data[1].id").value(String.valueOf(STORE_A_FAR)))
                .andExpect(jsonPath("$.data[2].id").value(String.valueOf(STORE_A_NO_COORD)))
                .andExpect(jsonPath("$.data[2].distanceMeters").isEmpty());

        // 首页聚合：自动拼装商品分组与实时库存（5001 有货 15，5002 售罄 0）
        mvc.perform(get("/api/mall/v1/" + codeA + "/home").param("storeId", String.valueOf(STORE_A_NEAR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.currentStore.id").value(String.valueOf(STORE_A_NEAR)))
                .andExpect(jsonPath("$.data.productGroups[0].title").value("本店热卖"))
                .andExpect(jsonPath("$.data.productGroups[0].products.length()").value(2))
                .andExpect(jsonPath("$.data.productGroups[0].products[0].hqProductId").value("5001"))
                .andExpect(jsonPath("$.data.productGroups[0].products[0].totalStock").value(15))
                .andExpect(jsonPath("$.data.productGroups[0].products[0].soldOut").value(false))
                .andExpect(jsonPath("$.data.productGroups[0].products[0].presaleHint").value("需提前 4 小时预订"))
                .andExpect(jsonPath("$.data.productGroups[0].products[1].hqProductId").value("5002"))
                .andExpect(jsonPath("$.data.productGroups[0].products[1].totalStock").value(0))
                .andExpect(jsonPath("$.data.productGroups[0].products[1].soldOut").value(true));

        // 分类树与商品列表
        mvc.perform(get("/api/mall/v1/" + codeA + "/catalog/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data[0].name").value("生日蛋糕"));

        mvc.perform(get("/api/mall/v1/" + codeA + "/catalog/products")
                        .param("storeId", String.valueOf(STORE_A_NEAR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.list.length()").value(2));

        // 商品详情：补全各 SKU 实时库存与提前预订提示
        mvc.perform(get("/api/mall/v1/" + codeA + "/catalog/products/5001")
                        .param("storeId", String.valueOf(STORE_A_NEAR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.title").value("柑橘伯爵鲜奶生日蛋糕"))
                .andExpect(jsonPath("$.data.presaleHint").value("需提前 4 小时预订"))
                .andExpect(jsonPath("$.data.totalStock").value(15))
                .andExpect(jsonPath("$.data.skus[0].availableStock").value(15))
                .andExpect(jsonPath("$.data.skus[0].soldOut").value(false))
                .andExpect(jsonPath("$.data.skus[1].availableStock").value(0))
                .andExpect(jsonPath("$.data.skus[1].soldOut").value(true));

        // 定位接口在 GeoClient 未启用时优雅降级不报错
        mvc.perform(get("/api/mall/v1/" + codeA + "/location/reverse")
                        .param("lat", "31.2230")
                        .param("lng", "121.4450"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.enabled").value(false));

        assertThat(jdbc.sql("SELECT COUNT(*) FROM mall_home_config WHERE merchant_id = ?")
                .param(MERCHANT_A).query(Long.class).single()).isEqualTo(1L);
    }

    @TestConfiguration
    static class StubCatalogConfig {

        @Bean
        @Primary
        ProductQueryApi stubProductQueryApi() {
            ProductCard card1 = ProductCard.builder()
                    .hqProductId(5001L).productId(5001L).categoryId(101L)
                    .title("柑橘伯爵鲜奶生日蛋糕").subtitle("法国动物奶油现裱")
                    .mainImageKey("https://cdn.example.com/cake1.jpg")
                    .minPrice(19800L).minOriginalPrice(23800L)
                    .fulfillmentType(FulfillmentType.BOTH).presaleLeadMinutes(240)
                    .build();
            ProductCard card2 = ProductCard.builder()
                    .hqProductId(5002L).productId(5002L).categoryId(101L)
                    .title("法式焦糖海盐千层").subtitle("6寸整模")
                    .mainImageKey("https://cdn.example.com/cake2.jpg")
                    .minPrice(15800L).minOriginalPrice(18800L)
                    .fulfillmentType(FulfillmentType.PICKUP_ONLY).presaleLeadMinutes(0)
                    .build();

            ProductDetail detail1 = ProductDetail.builder()
                    .card(card1)
                    .imageKeys(List.of("https://cdn.example.com/cake1.jpg"))
                    .detailHtml("<p>现裱直出</p>")
                    .sevenDayReturn(false)
                    .skus(List.of(
                            SellableSku.builder()
                                    .productId(5001L).skuId(50011L).hqProductId(5001L).hqSkuId(50011L)
                                    .categoryId(101L).title(card1.getTitle()).specText("6寸 / 海盐橘子")
                                    .imageKey(card1.getMainImageKey()).price(19800L).originalPrice(23800L)
                                    .fulfillmentType(FulfillmentType.BOTH).presaleLeadMinutes(240)
                                    .sevenDayReturn(false).weightGrams(800).onSale(true)
                                    .options(List.of(ProductOption.builder()
                                            .optionId(1L).name("蜡烛配件").type(OptionType.SELECT).required(false)
                                            .choices(List.of("数字蜡烛", "螺旋蜡烛", "不需要")).build()))
                                    .build(),
                            SellableSku.builder()
                                    .productId(5001L).skuId(50012L).hqProductId(5001L).hqSkuId(50012L)
                                    .categoryId(101L).title(card1.getTitle()).specText("8寸 / 伯爵红茶")
                                    .imageKey(card1.getMainImageKey()).price(26800L).originalPrice(29800L)
                                    .fulfillmentType(FulfillmentType.BOTH).presaleLeadMinutes(240)
                                    .sevenDayReturn(false).weightGrams(1200).onSale(true)
                                    .build()))
                    .build();
            ProductDetail detail2 = ProductDetail.builder()
                    .card(card2)
                    .imageKeys(List.of("https://cdn.example.com/cake2.jpg"))
                    .detailHtml("<p>千层手作</p>")
                    .sevenDayReturn(false)
                    .skus(List.of(SellableSku.builder()
                            .productId(5002L).skuId(50021L).hqProductId(5002L).hqSkuId(50021L)
                            .categoryId(101L).title(card2.getTitle()).specText("6寸")
                            .imageKey(card2.getMainImageKey()).price(15800L).originalPrice(18800L)
                            .fulfillmentType(FulfillmentType.PICKUP_ONLY).presaleLeadMinutes(0)
                            .sevenDayReturn(false).weightGrams(700).onSale(true)
                            .build()))
                    .build();

            Map<Long, ProductCard> cards = Map.of(5001L, card1, 5002L, card2);
            Map<Long, ProductDetail> details = Map.of(5001L, detail1, 5002L, detail2);

            return new ProductQueryApi() {
                @Override
                public CursorPageResult<ProductCard> listOnSale(long storeId, Long categoryId, String cursor, int pageSize) {
                    return new CursorPageResult<>(List.of(card1, card2), null, false);
                }

                @Override
                public List<ProductCard> listByHqProductIds(long storeId, List<Long> hqProductIds) {
                    return hqProductIds.stream().map(cards::get).filter(java.util.Objects::nonNull).toList();
                }

                @Override
                public Optional<ProductDetail> detail(long storeId, long hqProductId) {
                    return Optional.ofNullable(details.get(hqProductId));
                }

                @Override
                public List<CategoryNode> categories() {
                    return List.of(CategoryNode.builder().id(101L).name("生日蛋糕").sort(1).build());
                }
            };
        }

        @Bean
        @ConditionalOnMissingBean(StockApi.class)
        StockApi stubStockApi() {
            return new StockApi() {
                @Override
                public Map<Long, Integer> available(long locationId, Collection<Long> skuIds) {
                    Map<Long, Integer> result = new LinkedHashMap<>();
                    for (Long skuId : skuIds) {
                        result.put(skuId, skuId == 50011L ? 15 : 0);
                    }
                    return result;
                }

                @Override
                public void deduct(long locationId, List<StockLine> lines, String bizNo) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public void restore(long locationId, List<StockLine> lines, StockBizType bizType, String bizNo) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public void initZero(long locationId, Collection<Long> skuIds) {
                    throw new UnsupportedOperationException();
                }
            };
        }
    }
}
