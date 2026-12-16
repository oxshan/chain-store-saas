package com.chainstore.app.arch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * 架构规则：
 * <ol>
 *   <li>模块之间只能依赖对方的 api 包；common 不依赖业务模块；业务模块不依赖 app。</li>
 *   <li>模块只能访问自己前缀的表：实体的 @TableName、Mapper 注解和 XML 里手写的 SQL 都检查。</li>
 *   <li>商户业务表的实体必须继承 MerchantEntity。</li>
 * </ol>
 * 第二部分的测试用 {@code fixture} 包里故意写错的类证明这些规则真的能抓到违规。
 */
class ModuleBoundaryTest {

    private static final String ROOT = "com.chainstore";
    private static final String FIXTURE_ROOT = "com.chainstore.app.arch.fixture";

    private static JavaClasses production;
    private static JavaClasses fixtures;
    private static final ModuleRules RULES = new ModuleRules(ROOT);
    private static final ModuleRules FIXTURE_RULES = new ModuleRules(FIXTURE_ROOT);

    /**
     * 允许用 {@code @InterceptorIgnore(tenantLine = "true")} 跳过多租户插件的方法（{@code 类全名#方法名}）。
     * 以后要往白名单加方法，必须先经架构师同意（在 issue / PR 里说明理由并得到确认），不要为了让代码跑通自己加。
     */
    private static final Set<String> TENANT_IGNORE_WHITELIST = Set.of(
            // 登录时还没有商户上下文，按已验证身份的 account_id 列出该账号所属的全部商户（只读，F2 经架构师确认）
            "com.chainstore.auth.mapper.MerchantStaffMapper#selectAllMerchantsOfAccount",
            // 微信异步回调入口尚无商户上下文，按全局唯一 pay_no 只读反查 merchant_id 后立即切入 MerchantContext.callAs（F12）
            "com.chainstore.payment.mapper.PayPaymentMapper#selectMerchantLookupByPayNo",
            // 定时查单补偿扫描全平台超期 CREATED 支付单（只读），逐笔按 merchant_id 切入 MerchantContext.callAs（F12）
            "com.chainstore.payment.mapper.PayPaymentMapper#selectCreatedForReconcile",
            // 微信退款异步回调入口尚无商户上下文，按全局唯一 refund_no 只读反查 merchant_id 后立即切入 MerchantContext.callAs（F12）
            "com.chainstore.payment.mapper.PayRefundMapper#selectMerchantLookupByRefundNo",
            // 快递 100 异步回调入口尚无商户上下文，按 (company_code, waybill_no) 只读反查命中包裹后立即切入 MerchantContext.runAs（F16）
            "com.chainstore.fulfillment.mapper.ShipmentMapper#selectByCompanyAndWaybillAcrossMerchants",
            // 订单定时兜底扫描全平台到期未支付 PAY 单（只读），逐笔切入 MerchantContext 后取消（F13-2）
            "com.chainstore.order.mapper.OrderMapper#selectPayExpiredUnpaidAcrossMerchants",
            // 订单定时兜底扫描全平台到期已发货 SHOP 单（只读），逐笔切入 MerchantContext 后自动确认收货（F13-2）
            "com.chainstore.order.mapper.OrderMapper#selectShopExpiredShippedAcrossMerchants",
            // 订单定时兜底扫描全平台售后期到期已收货 SHOP 单（只读），逐笔切入 MerchantContext 后自动完结（F13-2）
            "com.chainstore.order.mapper.OrderMapper#selectShopExpiredReceivedAcrossMerchants",
            // 订单定时兜底扫描存在超期未自提候选单的商户列表（只读），逐商户切入 MerchantContext 后标记（F13-2）
            "com.chainstore.order.mapper.OrderMapper#selectShopPickupOverdueCandidateMerchantIdsAcrossMerchants");

    @BeforeAll
    static void importClasses() {
        production = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(ROOT);
        fixtures = new ClassFileImporter().importPackages(FIXTURE_ROOT);
    }

    // ---------- 正式代码 ----------

    @Test
    void everyBackendModuleIsOnTheClasspathAndRegistered() {
        // 新增模块时必须同时：建 Maven 模块、加进 app 的依赖、在 ModuleRules 里登记表前缀
        for (String module : ModuleRules.MODULE_TABLE_PREFIX.keySet()) {
            assertThat(production.containPackage(ROOT + "." + module + ".api")).as(module + ".api 包").isTrue();
            // 实现代码：旧结构在 internal 包，CONVENTIONS 1.1 的新结构在 service 等包（旧模块的重构见 issue #33）
            assertThat(production.containPackage(ROOT + "." + module + ".internal")
                    || production.containPackage(ROOT + "." + module + ".service"))
                    .as(module + " 的实现包（internal 或 service）").isTrue();
        }
        assertThat(ModuleRules.MODULE_TABLE_PREFIX.values()).doesNotHaveDuplicates().doesNotContain(ModuleRules.SHARED_PREFIX);
    }

    @Test
    void modulesOnlyDependOnOtherModulesApi() {
        RULES.modulesOnlyDependOnOtherModulesApi().check(production);
        RULES.apiDoesNotDependOnInternal().check(production);
    }

    @Test
    void modulesOnlyAccessTablesWithTheirOwnPrefix() {
        RULES.entitiesUseOwnTablePrefix().check(production);
        RULES.mappersOnlyTouchOwnTables().check(production);
        assertThat(xmlMapperViolations(RULES)).isEmpty();
    }

    @Test
    void onlyWhitelistedMethodsSkipTheTenantPlugin() {
        ModuleRules.tenantLineIgnoreOnlyOn(TENANT_IGNORE_WHITELIST).check(production);
    }

    @Test
    void tenantPluginBypassOutsideTheWhitelistIsDetected() {
        Set<String> fixtureWhitelist = Set.of(FIXTURE_ROOT + ".order.internal.TenantBypassFixtureMapper#allowedCrossMerchantRead");
        assertThatThrownBy(() -> ModuleRules.tenantLineIgnoreOnlyOn(fixtureWhitelist).check(fixtures))
                .isInstanceOf(AssertionError.class)
                // 方法上、不在白名单
                .hasMessageContaining("TenantBypassFixtureMapper#notWhitelisted")
                // 换个写法（"on"）也算开启
                .hasMessageContaining("TenantBypassFixtureMapper#sneakyOn")
                // 类上：整个 Mapper 跳过，一律违规
                .hasMessageContaining("ClassLevelTenantBypassMapper 在类上用 @InterceptorIgnore")
                .satisfies(e -> assertThat(e.getMessage())
                        .doesNotContain("#allowedCrossMerchantRead")
                        .doesNotContain("#tenantLineExplicitlyOff")
                        .doesNotContain("#otherInterceptorOnly"));
    }

    @Test
    void merchantTablesExtendMerchantEntity() {
        RULES.merchantTablesExtendMerchantEntity().check(production);
    }

    // ---------- 规则自身的测试：故意违规的 fixture ----------

    @Test
    void crossModuleInternalAccessIsDetected() {
        assertThatThrownBy(() -> FIXTURE_RULES.modulesOnlyDependOnOtherModulesApi().check(fixtures))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("OrderServiceReachingIntoInventory")
                .hasMessageContaining("只能依赖 inventory 模块的 api 包")
                .hasMessageContaining("common 不能依赖业务模块")
                // 通过 api 包的依赖不算违规
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("OrderServiceUsingInventoryApi"));
    }

    @Test
    void apiLeakingInternalTypesIsDetected() {
        assertThatThrownBy(() -> FIXTURE_RULES.apiDoesNotDependOnInternal().check(fixtures))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("LeakyOrderApi");
    }

    @Test
    void entityOnAnotherModulesTableIsDetected() {
        assertThatThrownBy(() -> FIXTURE_RULES.entitiesUseOwnTablePrefix().check(fixtures))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("OrderEntityOnInventoryTable")
                .hasMessageContaining("inv_sku_stock")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("GoodOrderEntity"));
    }

    @Test
    void mapperSqlTouchingAnotherModulesTableOrLivingOutsideMapperPackageIsDetected() {
        assertThatThrownBy(() -> FIXTURE_RULES.mappersOnlyTouchOwnTables().check(fixtures))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("joinStock")
                .hasMessageContaining("inv_sku_stock")
                .hasMessageContaining("MapperOutsideInternal")
                .hasMessageContaining("MapperInLookalikePackage")
                // mapper 包（以及过渡期的 internal 包）里的 Mapper 不报
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("ownTablesOnly").doesNotContain("OrderMapperInMapperPackage"));
    }

    @Test
    void merchantTableEntityNotExtendingMerchantEntityIsDetected() {
        assertThatThrownBy(() -> FIXTURE_RULES.merchantTablesExtendMerchantEntity().check(fixtures))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("StockEntityWithoutMerchantBase")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("GoodOrderEntity"));
    }

    @Test
    void sqlTableExtraction() {
        assertThat(ModuleRules.foreignTables("SELECT * FROM ord_order o WHERE o.id = 1", "ord_")).isEmpty();
        assertThat(ModuleRules.foreignTables(
                "select o.id from ord_order o left join `inv_sku_stock` s on s.sku_id = o.sku_id", "ord_"))
                .containsExactly("inv_sku_stock");
        assertThat(ModuleRules.foreignTables("INSERT INTO pay_payment (id) VALUES (1)", "ord_")).containsExactly("pay_payment");
        assertThat(ModuleRules.foreignTables("UPDATE\n  mbr_member SET points_balance = 0", "ord_")).containsExactly("mbr_member");
        assertThat(ModuleRules.foreignTables("DELETE FROM chain_store.prd_sku WHERE id = 1", "ord_")).containsExactly("prd_sku");
        assertThat(ModuleRules.foreignTables(
                "SELECT * FROM ord_order WHERE id IN (SELECT order_id FROM ful_shipment)", "ord_")).containsExactly("ful_shipment");
        // 不是表名的地方不误报：列名、字符串、注释、FOR UPDATE、ON DUPLICATE KEY UPDATE
        assertThat(ModuleRules.foreignTables(
                "SELECT pay_amount, store_scope FROM ord_order WHERE remark = 'from inv_sku_stock' /* join pay_payment */ FOR UPDATE",
                "ord_")).isEmpty();
        assertThat(ModuleRules.foreignTables(
                "INSERT INTO ord_cart_item (id, qty) VALUES (1, 1) ON DUPLICATE KEY UPDATE qty = qty + 1", "ord_")).isEmpty();
        // 没有模块前缀的表同样不允许
        assertThat(ModuleRules.foreignTables("SELECT * FROM user", "ord_")).containsExactly("user");
    }

    @Test
    void xmlMapperSqlIsCheckedToo() {
        // fixture 的 XML 在 src/test/resources/archfixture/ 下，namespace 指向 order 模块却访问了库存表
        assertThat(xmlMapperViolations(FIXTURE_RULES, "classpath*:archfixture/*.xml"))
                .singleElement().asString()
                .contains("BadOrderMapper.xml").contains("inv_stock_ledger");
    }

    /** 检查 classpath 上所有 MyBatis XML（mapper 目录下）：按 namespace 判断属于哪个模块，SQL 里只能出现本模块前缀的表。 */
    private static List<String> xmlMapperViolations(ModuleRules rules) {
        return xmlMapperViolations(rules, "classpath*:mapper/**/*.xml");
    }

    private static List<String> xmlMapperViolations(ModuleRules rules, String locationPattern) {
        Pattern namespace = Pattern.compile("<mapper[^>]*\\snamespace\\s*=\\s*\"([^\"]+)\"");
        List<String> violations = new ArrayList<>();
        try {
            for (Resource resource : new PathMatchingResourcePatternResolver().getResources(locationPattern)) {
                String xml = resource.getContentAsString(StandardCharsets.UTF_8);
                Matcher matcher = namespace.matcher(xml);
                if (!matcher.find()) {
                    continue;
                }
                String mapperClass = matcher.group(1);
                int lastDot = mapperClass.lastIndexOf('.');
                String unit = lastDot < 0 ? null : rules.unitOf(mapperClass.substring(0, lastDot));
                if (unit == null) {
                    violations.add(resource.getFilename() + " 的 namespace " + mapperClass + " 不在任何模块的包里");
                    continue;
                }
                String sql = xml.replaceAll("(?s)<!--.*?-->", " ").replaceAll("<[^>]+>", " ");
                Set<String> foreign = ModuleRules.foreignTables(sql, rules.prefixOf(unit));
                if (!foreign.isEmpty()) {
                    violations.add(resource.getFilename() + "（" + unit + " 模块）访问了其他前缀的表 " + foreign);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return violations;
    }
}
