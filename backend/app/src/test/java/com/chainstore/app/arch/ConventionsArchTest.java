package com.chainstore.app.arch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * CONVENTIONS.md（§1.1–§1.4）代码规范自动门禁：
 * <ol>
 *   <li>分层依赖：Controller 禁止直接依赖 Mapper、公共方法签名禁止暴露 model 实体；Mapper 仅限本模块 service.impl / job / mq 使用。</li>
 *   <li>MyBatis 规范：禁止 Wrappers / *Wrapper、禁止 SQL 注解；Mapper XML 禁止 SELECT *，含 SQL 的 XML 必须定义 BaseResultMap 与 Base_Column_List。</li>
 *   <li>命名与包归属：Controller 位于 ..controller..（或 common.web）且以 Controller 结尾；api 实现位于 ..service.impl.. 或 ..config..。</li>
 * </ol>
 * 第二部分用 {@code fixture} 与 {@code archfixture/*.xml} 的正反夹具证明每条规则都能精准抓到违规且不误报。
 */
class ConventionsArchTest {

    private static JavaClasses production;
    private static JavaClasses fixtures;
    private static final ModuleRules RULES = new ModuleRules(ModuleBoundaryTest.ROOT);
    private static final ModuleRules FIXTURE_RULES = new ModuleRules(ModuleBoundaryTest.FIXTURE_ROOT);

    @BeforeAll
    static void importClasses() {
        production = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(ModuleBoundaryTest.ROOT);
        fixtures = new ClassFileImporter().importPackages(ModuleBoundaryTest.FIXTURE_ROOT);
    }

    // ---------- 正式代码全量门禁 ----------

    @Test
    void controllersDoNotDependOnMappersOrExposeModelEntities() {
        RULES.controllersMustNotDependOnMappers().check(production);
        RULES.controllerPublicMethodsMustNotExposeModelEntities().check(production);
    }

    @Test
    void mappersAreOnlyUsedByImplementationLayers() {
        RULES.mappersOnlyUsedByImplementationLayers().check(production);
    }

    @Test
    void productionCodeDoesNotUseMyBatisPlusWrappersOrSqlAnnotations() {
        RULES.noMyBatisPlusWrappers().check(production);
        RULES.noMyBatisSqlAnnotations().check(production);
    }

    @Test
    void controllersAndApiImplementationsFollowPackageAndNamingConventions() {
        RULES.controllersLiveInControllerPackageAndEndWithController().check(production);
        RULES.apiImplementationsLiveInServiceImplOrConfig().check(production);
    }

    @Test
    void mapperXmlsFollowConventions() {
        assertThat(RULES.xmlConventionViolations("classpath*:mapper/**/*.xml")).isEmpty();
    }

    // ---------- 规则自身的正反夹具测试 ----------

    @Test
    void controllerDependingOnMapperIsDetected() {
        assertThatThrownBy(() -> FIXTURE_RULES.controllersMustNotDependOnMappers().check(fixtures))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("BadOrderControllerUsingMapper")
                .hasMessageContaining("GoodOrderMapper")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("GoodOrderController"));
    }

    @Test
    void controllerExposingModelEntityInReturnOrParameterIsDetected() {
        assertThatThrownBy(() -> FIXTURE_RULES.controllerPublicMethodsMustNotExposeModelEntities().check(fixtures))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("BadOrderControllerExposingModel.detail")
                .hasMessageContaining("BadOrderControllerExposingModel.batch")
                .hasMessageContaining("GoodOrderEntity")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("GoodOrderController"));
    }

    @Test
    void mapperUsedOutsideImplementationLayersIsDetected() {
        assertThatThrownBy(() -> FIXTURE_RULES.mappersOnlyUsedByImplementationLayers().check(fixtures))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("BadOrderControllerUsingMapper")
                .hasMessageContaining("BadConvertUsingMapper")
                .hasMessageContaining("BadCrossModuleMapperCaller")
                // service.impl / job / mq 合法调用不报
                .satisfies(e -> assertThat(e.getMessage())
                        .doesNotContain("GoodOrderServiceImpl")
                        .doesNotContain("GoodOrderJob")
                        .doesNotContain("GoodOrderConsumer"));
    }

    @Test
    void myBatisPlusWrappersUsageIsDetected() {
        assertThatThrownBy(() -> FIXTURE_RULES.noMyBatisPlusWrappers().check(fixtures))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("BadWrapperService")
                .hasMessageContaining("Wrappers")
                .hasMessageContaining("QueryWrapper")
                .hasMessageContaining("LambdaQueryWrapper")
                .hasMessageContaining("UpdateWrapper")
                .hasMessageContaining("LambdaUpdateWrapper")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("GoodOrderServiceImpl"));
    }

    @Test
    void myBatisSqlAnnotationsAreDetected() {
        assertThatThrownBy(() -> FIXTURE_RULES.noMyBatisSqlAnnotations().check(fixtures))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("BadAnnotatedSqlMapper.ownTablesOnly")
                .hasMessageContaining("BadAnnotatedSqlMapper.closeOrder")
                .hasMessageContaining("BadAnnotatedSqlMapper.insertRaw")
                .hasMessageContaining("BadAnnotatedSqlMapper.deleteRaw")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("GoodOrderMapper"));
    }

    @Test
    void misplacedOrBadlyNamedControllersAreDetected() {
        assertThatThrownBy(() -> FIXTURE_RULES.controllersLiveInControllerPackageAndEndWithController().check(fixtures))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("BadMisplacedController")
                .hasMessageContaining("BadNamedOrderEndpoint")
                // controller 包和 common.web 里的合规 Controller 不报
                .satisfies(e -> assertThat(e.getMessage())
                        .doesNotContain("GoodOrderController")
                        .doesNotContain("GoodCommonErrorController"));
    }

    @Test
    void misplacedApiImplementationIsDetected() {
        assertThatThrownBy(() -> FIXTURE_RULES.apiImplementationsLiveInServiceImplOrConfig().check(fixtures))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("BadOrderApiImplInWrongPackage")
                .hasMessageContaining("OrderQueryApi")
                // service.impl 和 config 包里的实现不报
                .satisfies(e -> assertThat(e.getMessage())
                        .doesNotContain("GoodOrderQueryApiImpl")
                        .doesNotContain("GoodOrderApiConfigImpl"));
    }

    @Test
    void selectStarDetectionIgnoresCommentsAndCountStar() {
        assertThat(ModuleRules.containsSelectStar("SELECT * FROM ord_order")).isTrue();
        assertThat(ModuleRules.containsSelectStar("select distinct o.* from ord_order o")).isTrue();
        assertThat(ModuleRules.containsSelectStar("SELECT COUNT(*) FROM ord_order")).isFalse();
        assertThat(ModuleRules.containsSelectStar("/* SELECT * FROM ord_order */ SELECT id FROM ord_order")).isFalse();
        assertThat(ModuleRules.containsSelectStar("-- SELECT * FROM ord_order\nSELECT id FROM ord_order")).isFalse();
        assertThat(ModuleRules.containsSelectStar("SELECT 'select * from x' FROM ord_order")).isFalse();
    }

    @Test
    void xmlMapperConventionsAreEnforced() {
        List<String> violations = FIXTURE_RULES.xmlConventionViolations("classpath*:archfixture/*.xml");
        assertThat(violations)
                .hasSize(3)
                .anySatisfy(v -> assertThat(v).contains("BadSelectStarMapper.xml").contains("SELECT *"))
                .anySatisfy(v -> assertThat(v).contains("BadMissingBaseMapMapper.xml").contains("BaseResultMap"))
                .anySatisfy(v -> assertThat(v).contains("BadMissingBaseMapMapper.xml").contains("Base_Column_List"))
                .noneSatisfy(v -> assertThat(v).contains("GoodOrderMapper.xml"));
    }
}
