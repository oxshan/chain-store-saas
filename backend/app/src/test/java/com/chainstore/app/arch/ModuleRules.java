package com.chainstore.app.arch;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.common.tenant.MerchantTenantLineHandler;
import com.chainstore.common.tenant.TenantProperties;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaGenericArrayType;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.domain.JavaParameterizedType;
import com.tngtech.archunit.core.domain.JavaType;
import com.tngtech.archunit.core.domain.JavaTypeVariable;
import com.tngtech.archunit.core.domain.JavaWildcardType;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.ibatis.annotations.Mapper;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RestController;

/**
 * 模块边界与代码规范规则（tech-selection 第 2 节、data-model 第 0 节、CONVENTIONS.md §1.1–§1.4）。
 *
 * <p>规则按"根包"参数化：正式代码的根包是 {@code com.chainstore}，根包下第一段就是模块名
 * （{@code com.chainstore.order.service.X} 属于 order 模块）。测试用例用另一个根包验证规则确实能抓到违规。
 */
final class ModuleRules {

    /** 业务模块 → 表前缀。新增模块时在这里登记（同时更新 data-model 第 0 节）。 */
    static final Map<String, String> MODULE_TABLE_PREFIX = new LinkedHashMap<>();

    static {
        MODULE_TABLE_PREFIX.put("platform", "plat_");
        MODULE_TABLE_PREFIX.put("auth", "auth_");
        MODULE_TABLE_PREFIX.put("store", "store_");
        MODULE_TABLE_PREFIX.put("mall", "mall_");
        MODULE_TABLE_PREFIX.put("product", "prd_");
        MODULE_TABLE_PREFIX.put("inventory", "inv_");
        MODULE_TABLE_PREFIX.put("order", "ord_");
        MODULE_TABLE_PREFIX.put("fulfillment", "ful_");
        MODULE_TABLE_PREFIX.put("payment", "pay_");
        MODULE_TABLE_PREFIX.put("member", "mbr_");
        MODULE_TABLE_PREFIX.put("marketing", "mkt_");
    }

    /** common 和 app 只能用通用前缀的表。 */
    static final String SHARED_PREFIX = "sys_";
    private static final Set<String> SHARED = Set.of("common", "app");

    /** 禁止在生产代码中使用的 MyBatis-Plus 条件构造器（CONVENTIONS.md §1.4）。 */
    private static final Set<String> FORBIDDEN_WRAPPERS = Set.of(
            "com.baomidou.mybatisplus.core.toolkit.Wrappers",
            "com.baomidou.mybatisplus.core.conditions.query.QueryWrapper",
            "com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper",
            "com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper",
            "com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper");

    /** 禁止在生产代码中使用的 MyBatis SQL 注解（CONVENTIONS.md §1.4）。 */
    private static final Set<String> FORBIDDEN_MYBATIS_SQL_ANNOTATIONS = Set.of(
            "org.apache.ibatis.annotations.Select",
            "org.apache.ibatis.annotations.Update",
            "org.apache.ibatis.annotations.Insert",
            "org.apache.ibatis.annotations.Delete",
            "org.apache.ibatis.annotations.SelectProvider",
            "org.apache.ibatis.annotations.UpdateProvider",
            "org.apache.ibatis.annotations.InsertProvider",
            "org.apache.ibatis.annotations.DeleteProvider");

    private static final Pattern TABLE_REF = Pattern.compile(
            "\\b(?:from|join|into|update)\\s+`?([a-z_][a-z0-9_]*)`?(?:\\s*\\.\\s*`?([a-z_][a-z0-9_]*)`?)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern MAPPER_NAMESPACE = Pattern.compile("<mapper[^>]*\\snamespace\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern XML_SQL_STATEMENT = Pattern.compile("<(?:select|insert|update|delete)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern XML_BASE_RESULT_MAP = Pattern.compile(
            "<resultMap\\b[^>]*\\bid\\s*=\\s*[\"']BaseResultMap[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern XML_BASE_COLUMN_LIST = Pattern.compile(
            "<sql\\b[^>]*\\bid\\s*=\\s*[\"']Base_Column_List[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern SELECT_STAR = Pattern.compile(
            "\\bselect\\s+(?:distinct\\s+)?(?:`?[a-z_][a-z0-9_]*`?\\s*\\.\\s*)?\\*", Pattern.CASE_INSENSITIVE);

    private static final MerchantTenantLineHandler TENANT = new MerchantTenantLineHandler(new TenantProperties(null, null));

    private final String root;

    ModuleRules(String root) {
        this.root = root;
    }

    /** 类所属的单元：模块名、common、app；不在根包下返回 null。 */
    String unitOf(JavaClass javaClass) {
        return unitOf(javaClass.getPackageName());
    }

    String unitOf(String packageName) {
        if (!packageName.startsWith(root + ".")) {
            return null;
        }
        String rest = packageName.substring(root.length() + 1);
        int dot = rest.indexOf('.');
        String first = dot < 0 ? rest : rest.substring(0, dot);
        return MODULE_TABLE_PREFIX.containsKey(first) || SHARED.contains(first) ? first : null;
    }

    String prefixOf(String unit) {
        return MODULE_TABLE_PREFIX.getOrDefault(unit, SHARED_PREFIX);
    }

    private boolean isModule(String unit) {
        return unit != null && MODULE_TABLE_PREFIX.containsKey(unit);
    }

    /** 类位于这个包或它的子包里（精确到包名分段，{@code x.mapper} 不匹配 {@code x.mapperfoo}）。 */
    private static boolean inPackage(JavaClass item, String pkg) {
        return inPackage(item.getPackageName(), pkg);
    }

    private static boolean inPackage(String actual, String pkg) {
        return actual.equals(pkg) || actual.startsWith(pkg + ".");
    }

    /** 包名包含精确的连续段（如 {@code mapper}、{@code controller}、{@code service.impl}）。 */
    private static boolean hasPackageSegment(String packageName, String segmentPath) {
        String padded = "." + packageName + ".";
        return padded.contains("." + segmentPath + ".");
    }

    private boolean isApi(JavaClass target, String module) {
        return inPackage(target, root + "." + module + ".api");
    }

    private boolean isMapper(JavaClass item) {
        return !item.isEquivalentTo(BaseMapper.class)
                && (item.isAnnotatedWith(Mapper.class) || item.isAssignableTo(BaseMapper.class));
    }

    private boolean isController(JavaClass item) {
        return item.isAnnotatedWith(RestController.class) || item.isAnnotatedWith(Controller.class);
    }

    private boolean isModelEntity(JavaClass item) {
        String unit = unitOf(item);
        return unit != null && (hasPackageSegment(item.getPackageName(), "model") || item.isAnnotatedWith(TableName.class));
    }

    // ---------- 规则 1：模块之间只能依赖对方的 api 包；禁止 internal 包 ----------

    ArchRule modulesOnlyDependOnOtherModulesApi() {
        return ArchRuleDefinition.classes().that().resideInAPackage(root + "..")
                .should(new ArchCondition<>("只通过 api 包依赖其他模块") {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        String from = unitOf(item);
                        if (from == null) {
                            return;
                        }
                        for (Dependency dependency : item.getDirectDependenciesFromSelf()) {
                            JavaClass target = dependency.getTargetClass();
                            String to = unitOf(target);
                            if (to == null || to.equals(from)) {
                                continue;
                            }
                            String problem = null;
                            if ("common".equals(from)) {
                                problem = "common 不能依赖业务模块或 app";
                            } else if ("app".equals(to)) {
                                problem = "业务模块不能依赖 app";
                            } else if (isModule(to) && !isApi(target, to)) {
                                problem = "只能依赖 " + to + " 模块的 api 包";
                            }
                            if (problem != null) {
                                events.add(SimpleConditionEvent.violated(dependency, problem + "：" + dependency.getDescription()));
                            }
                        }
                    }
                })
                .allowEmptyShould(true)
                .because("模块之间只能依赖对方的 api 包（tech-selection 第 2 节）");
    }

    /** 业务模块禁止再存在 internal 平铺包（CONVENTIONS.md §1.1）。 */
    ArchRule noInternalPackages() {
        return ArchRuleDefinition.noClasses()
                .should().resideInAPackage(root + ".*.internal..")
                .allowEmptyShould(true)
                .because("业务代码禁止放回 internal 平铺包（CONVENTIONS.md §1.1）");
    }

    /** api 包只暴露给其他模块，只能依赖本模块 api 与 common（CONVENTIONS.md §1.2）。 */
    ArchRule apiOnlyDependsOnOwnApiAndCommon() {
        return ArchRuleDefinition.classes().that().resideInAPackage(root + ".*.api..")
                .should(new ArchCondition<>("只依赖本模块 api 包与 common") {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        String from = unitOf(item);
                        if (!isModule(from)) {
                            return;
                        }
                        for (Dependency dependency : item.getDirectDependenciesFromSelf()) {
                            JavaClass target = dependency.getTargetClass();
                            String to = unitOf(target);
                            if (to == null || "common".equals(to)) {
                                continue;
                            }
                            if (!to.equals(from) || !isApi(target, from)) {
                                events.add(SimpleConditionEvent.violated(
                                        dependency,
                                        "api 包只能依赖本模块 api 与 common，禁止依赖 " + target.getName() + "："
                                                + dependency.getDescription()));
                            }
                        }
                    }
                })
                .allowEmptyShould(true)
                .because("api 包暴露给其他模块，只能依赖本模块 api 与 common（CONVENTIONS.md §1.2）");
    }

    // ---------- 规则 2：模块内分层依赖（CONVENTIONS.md §1.2） ----------

    /** Controller 禁止直接依赖 Mapper。 */
    ArchRule controllersMustNotDependOnMappers() {
        return ArchRuleDefinition.classes().that().resideInAPackage(root + "..")
                .should(new ArchCondition<>("Controller 不直接依赖 Mapper") {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        if (unitOf(item) == null) {
                            return;
                        }
                        if (!isController(item) && !hasPackageSegment(item.getPackageName(), "controller")) {
                            return;
                        }
                        for (Dependency dependency : item.getDirectDependenciesFromSelf()) {
                            JavaClass target = dependency.getTargetClass();
                            if (unitOf(target) != null
                                    && (isMapper(target) || hasPackageSegment(target.getPackageName(), "mapper"))) {
                                events.add(SimpleConditionEvent.violated(
                                        dependency,
                                        item.getName() + " 是 Controller，禁止直接依赖 Mapper " + target.getName()));
                            }
                        }
                    }
                })
                .allowEmptyShould(true)
                .because("Controller 必须通过 Service 调用，禁止直接依赖 Mapper（CONVENTIONS.md §1.2）");
    }

    /** Controller 公共方法的入参和返回值（含泛型参数）禁止出现 model 实体类（实体不出 Controller）。 */
    ArchRule controllerPublicMethodsMustNotExposeModelEntities() {
        return ArchRuleDefinition.classes().that().resideInAPackage(root + "..")
                .should(new ArchCondition<>("Controller 公共方法签名不暴露 model 实体") {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        if (unitOf(item) == null) {
                            return;
                        }
                        if (!isController(item) && !hasPackageSegment(item.getPackageName(), "controller")) {
                            return;
                        }
                        for (JavaMethod method : item.getMethods()) {
                            if (!method.getModifiers().contains(JavaModifier.PUBLIC)) {
                                continue;
                            }
                            for (JavaClass type : collectReferencedClasses(method.getReturnType())) {
                                if (isModelEntity(type)) {
                                    events.add(SimpleConditionEvent.violated(
                                            method,
                                            method.getFullName() + " 的返回值暴露了实体类 " + type.getName()));
                                }
                            }
                            for (JavaType paramType : method.getParameterTypes()) {
                                for (JavaClass type : collectReferencedClasses(paramType)) {
                                    if (isModelEntity(type)) {
                                        events.add(SimpleConditionEvent.violated(
                                                method,
                                                method.getFullName() + " 的参数暴露了实体类 " + type.getName()));
                                    }
                                }
                            }
                        }
                    }
                })
                .allowEmptyShould(true)
                .because("Controller 入参 / 出参必须使用 DTO，禁止暴露 model 实体（CONVENTIONS.md §1.2 & §1.5）");
    }

    /** Mapper 只能被本单元的 service.impl / job / mq（及 common.autoconfigure）依赖。 */
    ArchRule mappersOnlyUsedByImplementationLayers() {
        return ArchRuleDefinition.classes().that().resideInAPackage(root + "..")
                .should(new ArchCondition<>("Mapper 只被本模块 service.impl / job / mq 使用") {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        String from = unitOf(item);
                        if (from == null || hasPackageSegment(item.getPackageName(), "mapper")) {
                            return;
                        }
                        for (Dependency dependency : item.getDirectDependenciesFromSelf()) {
                            JavaClass target = dependency.getTargetClass();
                            String to = unitOf(target);
                            if (to == null || !isMapper(target)) {
                                continue;
                            }
                            if (!from.equals(to)) {
                                events.add(SimpleConditionEvent.violated(
                                        dependency,
                                        item.getName() + " 禁止跨模块依赖 " + target.getName()));
                                continue;
                            }
                            if (!isAllowedMapperCaller(item, from)) {
                                events.add(SimpleConditionEvent.violated(
                                        dependency,
                                        item.getName() + " 位于不允许调用 Mapper 的包，仅 service.impl / job / mq 可依赖 "
                                                + target.getName()));
                            }
                        }
                    }
                })
                .allowEmptyShould(true)
                .because("Mapper 只能被本模块 service.impl / job / mq 等实现层使用（CONVENTIONS.md §1.2）");
    }

    private boolean isAllowedMapperCaller(JavaClass caller, String unit) {
        String pkg = caller.getPackageName();
        if (isModule(unit)) {
            return inPackage(pkg, root + "." + unit + ".service.impl")
                    || inPackage(pkg, root + "." + unit + ".job")
                    || inPackage(pkg, root + "." + unit + ".mq");
        }
        return hasPackageSegment(pkg, "service.impl")
                || hasPackageSegment(pkg, "job")
                || hasPackageSegment(pkg, "mq")
                || ("common".equals(unit) && inPackage(pkg, root + ".common.autoconfigure"));
    }

    // ---------- 规则 3：MyBatis / MyBatis-Plus 规范禁令（CONVENTIONS.md §1.4） ----------

    /** 生产代码禁止依赖或调用 MyBatis-Plus Wrappers / *Wrapper。 */
    ArchRule noMyBatisPlusWrappers() {
        return ArchRuleDefinition.classes().that().resideInAPackage(root + "..")
                .should(new ArchCondition<>("不使用 MyBatis-Plus Wrappers / QueryWrapper / UpdateWrapper") {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        if (unitOf(item) == null) {
                            return;
                        }
                        for (Dependency dependency : item.getDirectDependenciesFromSelf()) {
                            String targetName = dependency.getTargetClass().getName();
                            if (FORBIDDEN_WRAPPERS.contains(targetName)) {
                                events.add(SimpleConditionEvent.violated(
                                        dependency,
                                        item.getName() + " 禁止使用 " + targetName + "，条件查询与更新请写在 Mapper XML 中"));
                            }
                        }
                    }
                })
                .allowEmptyShould(true)
                .because("禁止在生产代码中使用 Wrappers / QueryWrapper / UpdateWrapper（CONVENTIONS.md §1.4）");
    }

    /** 生产代码禁止使用 MyBatis SQL 注解（@Select/@Update/@Insert/@Delete/*Provider）。 */
    ArchRule noMyBatisSqlAnnotations() {
        return ArchRuleDefinition.classes().that().resideInAPackage(root + "..")
                .should(new ArchCondition<>("不使用 MyBatis SQL 注解（@Select/@Update/@Insert/@Delete/*Provider）") {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        if (unitOf(item) == null) {
                            return;
                        }
                        for (JavaMethod method : item.getMethods()) {
                            for (JavaAnnotation<JavaMethod> annotation : method.getAnnotations()) {
                                String annName = annotation.getRawType().getName();
                                if (FORBIDDEN_MYBATIS_SQL_ANNOTATIONS.contains(annName)) {
                                    events.add(SimpleConditionEvent.violated(
                                            method,
                                            method.getFullName() + " 禁止使用 @" + annotation.getRawType().getSimpleName()
                                                    + "，SQL 必须写在 Mapper XML 中"));
                                }
                            }
                        }
                    }
                })
                .allowEmptyShould(true)
                .because("禁止使用 MyBatis 注解写 SQL（CONVENTIONS.md §1.4）");
    }

    // ---------- 规则 4：命名与包归属规范（CONVENTIONS.md §1.1 & §1.3） ----------

    /** @RestController / @Controller 必须位于 ..controller..（或 common.web）且以 Controller 结尾。 */
    ArchRule controllersLiveInControllerPackageAndEndWithController() {
        return ArchRuleDefinition.classes().that().resideInAPackage(root + "..")
                .should(new ArchCondition<>("Controller 位于 ..controller..（或 common.web）且以 Controller 结尾") {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        String unit = unitOf(item);
                        if (unit == null || !isController(item)) {
                            return;
                        }
                        String pkg = item.getPackageName();
                        boolean validPkg = hasPackageSegment(pkg, "controller")
                                || ("common".equals(unit) && inPackage(pkg, root + ".common.web"));
                        if (!validPkg) {
                            events.add(SimpleConditionEvent.violated(
                                    item,
                                    item.getName() + " 带有 @Controller/@RestController，必须位于 ..controller.. 包（或 common.web）"));
                        }
                        if (!item.getSimpleName().endsWith("Controller")) {
                            events.add(SimpleConditionEvent.violated(
                                    item,
                                    item.getName() + " 带有 @Controller/@RestController，类名必须以 Controller 结尾"));
                        }
                    }
                })
                .allowEmptyShould(true)
                .because("Controller 包路径与命名须遵守 CONVENTIONS.md §1.1 & §1.3");
    }

    /** 实现 ..api.. 接口的非 api 包类必须位于 ..service.impl.. 或 ..config..。 */
    ArchRule apiImplementationsLiveInServiceImplOrConfig() {
        return ArchRuleDefinition.classes().that().resideInAPackage(root + "..")
                .should(new ArchCondition<>("实现 api 接口的类位于 ..service.impl.. 或 ..config..") {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        String unit = unitOf(item);
                        if (unit == null || item.isInterface() || hasPackageSegment(item.getPackageName(), "api")) {
                            return;
                        }
                        List<String> apiInterfaces = new ArrayList<>();
                        for (JavaClass iface : item.getAllRawInterfaces()) {
                            String ifaceUnit = unitOf(iface);
                            if (isModule(ifaceUnit) && isApi(iface, ifaceUnit)) {
                                apiInterfaces.add(iface.getName());
                            }
                        }
                        if (apiInterfaces.isEmpty()) {
                            return;
                        }
                        String pkg = item.getPackageName();
                        boolean validPkg = hasPackageSegment(pkg, "service.impl") || hasPackageSegment(pkg, "config");
                        if (!validPkg) {
                            events.add(SimpleConditionEvent.violated(
                                    item,
                                    item.getName() + " 实现了跨模块契约 " + apiInterfaces + "，必须位于 ..service.impl.. 或 ..config.."));
                        }
                    }
                })
                .allowEmptyShould(true)
                .because("跨模块 api 接口的实现须放在 service.impl 或 config 包（CONVENTIONS.md §1.1）");
    }

    // ---------- 规则 5：模块只能访问自己前缀的表、Mapper 包归属与命名 ----------

    /** 实体的 {@code @TableName} 必须是本模块前缀。 */
    ArchRule entitiesUseOwnTablePrefix() {
        return ArchRuleDefinition.classes().that().areAnnotatedWith(TableName.class)
                .should(new ArchCondition<>("映射到本模块前缀的表") {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        String unit = unitOf(item);
                        String table = item.getAnnotationOfType(TableName.class).value().toLowerCase(Locale.ROOT);
                        if (unit == null) {
                            events.add(SimpleConditionEvent.violated(item, item.getName() + " 不在任何模块的包里"));
                        } else if (!table.startsWith(prefixOf(unit))) {
                            events.add(SimpleConditionEvent.violated(item, item.getName() + " 映射到表 " + table
                                    + "，但 " + unit + " 模块只能使用前缀 " + prefixOf(unit)));
                        }
                    }
                })
                .allowEmptyShould(true)
                .because("表名前缀 = 模块归属，模块只能读写自己前缀的表（data-model 第 0 节）");
    }

    /**
     * Mapper 的包归属、命名与表前缀检查（已移除历史 internal 包过渡豁免）：
     * <ul>
     *   <li>业务模块的 Mapper 必须放在 {@code <root>.<模块>.mapper} 包（或子包）里（CONVENTIONS.md §1.1）；</li>
     *   <li>common / app 的 Mapper 必须放在包含精确 {@code mapper} 段的包里；</li>
     *   <li>类名必须以 {@code Mapper} 结尾（CONVENTIONS.md §1.3）；</li>
     *   <li>纵深防御：若存在 MyBatis 注解 SQL，也只允许访问本模块前缀的表。</li>
     * </ul>
     */
    ArchRule mappersOnlyTouchOwnTables() {
        return ArchRuleDefinition.classes().that().areAnnotatedWith(Mapper.class).or().areAssignableTo(BaseMapper.class)
                .should(new ArchCondition<>("位于 mapper 包、以 Mapper 结尾且只访问本模块前缀的表") {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        if (item.isEquivalentTo(BaseMapper.class)) {
                            return;
                        }
                        String unit = unitOf(item);
                        if (unit == null) {
                            events.add(SimpleConditionEvent.violated(item, item.getName() + " 不在任何模块的包里"));
                            return;
                        }
                        boolean validPkg = isModule(unit)
                                ? inPackage(item, root + "." + unit + ".mapper")
                                : hasPackageSegment(item.getPackageName(), "mapper");
                        if (!validPkg) {
                            events.add(SimpleConditionEvent.violated(item, item.getName() + " 必须放在 "
                                    + (isModule(unit) ? unit + ".mapper" : "..mapper") + " 包里（CONVENTIONS.md §1.1）"));
                        }
                        if (!item.getSimpleName().endsWith("Mapper")) {
                            events.add(SimpleConditionEvent.violated(item, item.getName() + " 类名必须以 Mapper 结尾（CONVENTIONS.md §1.3）"));
                        }
                        for (JavaMethod method : item.getMethods()) {
                            for (JavaAnnotation<JavaMethod> annotation : method.getAnnotations()) {
                                if (!annotation.getRawType().getPackageName().equals("org.apache.ibatis.annotations")) {
                                    continue;
                                }
                                Object value = annotation.get("value").orElse(null);
                                if (!(value instanceof String[] parts)) {
                                    continue;
                                }
                                for (String table : foreignTables(String.join(" ", parts), prefixOf(unit))) {
                                    events.add(SimpleConditionEvent.violated(method, method.getFullName() + " 的 SQL 访问了表 "
                                            + table + "，但 " + unit + " 模块只能使用前缀 " + prefixOf(unit)));
                                }
                            }
                        }
                    }
                })
                .allowEmptyShould(true)
                .because("Mapper 须位于 mapper 包、以 Mapper 结尾，且禁止跨模块访问表（data-model 第 0 节、CONVENTIONS.md §1.1 & §1.3）");
    }

    // ---------- 规则 6：多租户插件绕过白名单 & MerchantEntity 继承 ----------

    /**
     * 跳过多租户插件（{@code @InterceptorIgnore(tenantLine = ...)} 取值为开启）只允许出现在白名单里的方法上：
     * <ul>
     *   <li>方法上：方法必须在 {@code allowedMethods} 里，格式 {@code 类全名#方法名}；</li>
     *   <li>类 / 接口上：一律违规（会让整个 Mapper 的所有方法都跳过商户隔离）；</li>
     *   <li>"开启"按 MyBatis-Plus 的解析：{@code tenantLine} 不是空串、{@code "false"}、{@code "0"}、{@code "off"} 都算开启
     *       （例如 {@code "true"}、{@code "1"}、{@code "on"}），避免换个写法绕过检查。</li>
     * </ul>
     */
    static ArchRule tenantLineIgnoreOnlyOn(Set<String> allowedMethods) {
        return ArchRuleDefinition.classes().should(new ArchCondition<>("只在白名单方法上用 @InterceptorIgnore(tenantLine) 跳过多租户插件") {
            @Override
            public void check(JavaClass item, ConditionEvents events) {
                item.tryGetAnnotationOfType(InterceptorIgnore.class.getName()).ifPresent(annotation -> {
                    if (ignoresTenantLine(annotation)) {
                        events.add(SimpleConditionEvent.violated(item, item.getName()
                                + " 在类上用 @InterceptorIgnore 跳过了多租户插件：只允许加在白名单里的单个方法上"));
                    }
                });
                for (JavaMethod method : item.getMethods()) {
                    method.tryGetAnnotationOfType(InterceptorIgnore.class.getName()).ifPresent(annotation -> {
                        String key = item.getName() + "#" + method.getName();
                        if (ignoresTenantLine(annotation) && !allowedMethods.contains(key)) {
                            events.add(SimpleConditionEvent.violated(method, key
                                    + " 用 @InterceptorIgnore 跳过了多租户插件，但不在白名单里（加白名单须先经架构师同意）"));
                        }
                    });
                }
            }
        });
    }

    private static boolean ignoresTenantLine(JavaAnnotation<?> annotation) {
        Object value = annotation.get("tenantLine").orElse("");
        String text = value.toString().trim().toLowerCase(Locale.ROOT);
        return !(text.isEmpty() || text.equals("false") || text.equals("0") || text.equals("off"));
    }

    /** 商户业务表的实体必须继承 MerchantEntity（merchantId 不参与写入），平台级表除外。 */
    ArchRule merchantTablesExtendMerchantEntity() {
        return ArchRuleDefinition.classes().that().areAnnotatedWith(TableName.class)
                .should(new ArchCondition<>("继承 MerchantEntity（平台级表除外）") {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        String table = item.getAnnotationOfType(TableName.class).value();
                        boolean platformLevel = TENANT.ignoreTable(table);
                        boolean merchantEntity = item.isAssignableTo(MerchantEntity.class);
                        if (!platformLevel && !merchantEntity) {
                            events.add(SimpleConditionEvent.violated(item, item.getName() + "（表 " + table
                                    + "）是商户业务表，实体必须继承 MerchantEntity"));
                        }
                        if (platformLevel && merchantEntity) {
                            events.add(SimpleConditionEvent.violated(item, item.getName() + "（表 " + table
                                    + "）在多租户忽略清单里，是平台级表，不应继承 MerchantEntity"));
                        }
                    }
                })
                .allowEmptyShould(true)
                .because("merchant_id 只能由多租户插件写入（data-model 第 0 节、tech-selection 3.1）");
    }

    // ---------- 规则 7：SQL 与 Mapper XML 巡检 ----------

    /**
     * 从 SQL 里找出不属于指定前缀的表名（FROM / JOIN / INTO / UPDATE 后面的标识符）。
     * 用于 Mapper 注解和 XML 里手写的 SQL。
     */
    static Set<String> foreignTables(String sql, String ownPrefix) {
        String text = stripSqlCommentsAndLiterals(sql)
                .replaceAll("(?i)\\bon\\s+duplicate\\s+key\\s+update\\b", " ")
                .replaceAll("(?i)\\bfor\\s+update\\b", " ");
        Set<String> foreign = new LinkedHashSet<>();
        Matcher matcher = TABLE_REF.matcher(text);
        while (matcher.find()) {
            // schema.table 取后一段
            String table = (matcher.group(2) != null ? matcher.group(2) : matcher.group(1)).toLowerCase(Locale.ROOT);
            if (!table.startsWith(ownPrefix)) {
                foreign.add(table);
            }
        }
        return foreign;
    }

    /** 检查 SQL 文本（忽略注释与字符串字面量、大小写不敏感）是否包含 {@code SELECT *} 或 {@code SELECT alias.*}。 */
    static boolean containsSelectStar(String sql) {
        return SELECT_STAR.matcher(stripSqlCommentsAndLiterals(sql)).find();
    }

    private static String stripSqlCommentsAndLiterals(String sql) {
        return sql
                .replaceAll("(?s)/\\*.*?\\*/", " ")
                .replaceAll("--[^\\n]*", " ")
                .replaceAll("'(?:[^']|'')*'", "''");
    }

    /** 检查 classpath 上所有 MyBatis XML 的表前缀归属。 */
    List<String> xmlTablePrefixViolations(String locationPattern) {
        List<String> violations = new ArrayList<>();
        for (XmlMapperResource xml : loadMapperXmls(locationPattern)) {
            if (xml.unit() == null) {
                violations.add(xml.filename() + " 的 namespace " + xml.namespace() + " 不在任何模块的包里");
                continue;
            }
            Set<String> foreign = foreignTables(xml.sqlText(), prefixOf(xml.unit()));
            if (!foreign.isEmpty()) {
                violations.add(xml.filename() + "（" + xml.unit() + " 模块）访问了其他前缀的表 " + foreign);
            }
        }
        return violations;
    }

    /**
     * 检查 classpath 上所有 MyBatis XML 是否符合 CONVENTIONS.md §1.4：
     * <ul>
     *   <li>禁止包含 {@code SELECT *}（忽略 XML/SQL 注释与大小写，允许 {@code COUNT(*)}）；</li>
     *   <li>每个包含 SQL 语句（select/insert/update/delete）的 Mapper XML 必须定义
     *       {@code <resultMap id="BaseResultMap"} 与 {@code <sql id="Base_Column_List"}。</li>
     * </ul>
     */
    List<String> xmlConventionViolations(String locationPattern) {
        List<String> violations = new ArrayList<>();
        for (XmlMapperResource xml : loadMapperXmls(locationPattern)) {
            if (containsSelectStar(xml.sqlText())) {
                violations.add(xml.filename() + " 包含禁止的 SELECT *（请使用 <include refid=\"Base_Column_List\"/> 或显式列清单）");
            }
            if (XML_SQL_STATEMENT.matcher(xml.withoutXmlComments()).find()) {
                if (!XML_BASE_RESULT_MAP.matcher(xml.withoutXmlComments()).find()) {
                    violations.add(xml.filename() + " 缺少 <resultMap id=\"BaseResultMap\"> 定义");
                }
                if (!XML_BASE_COLUMN_LIST.matcher(xml.withoutXmlComments()).find()) {
                    violations.add(xml.filename() + " 缺少 <sql id=\"Base_Column_List\"> 定义");
                }
            }
        }
        return violations;
    }

    private List<XmlMapperResource> loadMapperXmls(String locationPattern) {
        List<XmlMapperResource> results = new ArrayList<>();
        try {
            for (Resource resource : new PathMatchingResourcePatternResolver().getResources(locationPattern)) {
                String raw = resource.getContentAsString(StandardCharsets.UTF_8);
                String withoutComments = raw.replaceAll("(?s)<!--.*?-->", " ");
                Matcher matcher = MAPPER_NAMESPACE.matcher(withoutComments);
                if (!matcher.find()) {
                    continue;
                }
                String mapperClass = matcher.group(1);
                int lastDot = mapperClass.lastIndexOf('.');
                String unit = lastDot < 0 ? null : unitOf(mapperClass.substring(0, lastDot));
                String sqlText = withoutComments.replaceAll("<[^>]+>", " ");
                results.add(new XmlMapperResource(resource.getFilename(), mapperClass, unit, withoutComments, sqlText));
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return results;
    }

    private record XmlMapperResource(
            String filename, String namespace, String unit, String withoutXmlComments, String sqlText) {
    }

    /** 递归收集 JavaType 及其泛型实参、通配符边界、数组元素涉及到的全部 JavaClass。 */
    private static Set<JavaClass> collectReferencedClasses(JavaType rootType) {
        Set<JavaClass> result = new LinkedHashSet<>();
        IdentityHashMap<JavaType, Boolean> visited = new IdentityHashMap<>();
        collectReferencedClasses(rootType, visited, result);
        return result;
    }

    private static void collectReferencedClasses(
            JavaType type, IdentityHashMap<JavaType, Boolean> visited, Set<JavaClass> out) {
        if (type == null || visited.put(type, Boolean.TRUE) != null) {
            return;
        }
        if (type instanceof JavaClass javaClass) {
            out.add(javaClass.isArray() ? javaClass.getBaseComponentType() : javaClass);
            return;
        }
        out.add(type.toErasure());
        if (type instanceof JavaParameterizedType parameterized) {
            for (JavaType arg : parameterized.getActualTypeArguments()) {
                collectReferencedClasses(arg, visited, out);
            }
        } else if (type instanceof JavaWildcardType wildcard) {
            for (JavaType bound : wildcard.getUpperBounds()) {
                collectReferencedClasses(bound, visited, out);
            }
            for (JavaType bound : wildcard.getLowerBounds()) {
                collectReferencedClasses(bound, visited, out);
            }
        } else if (type instanceof JavaGenericArrayType arrayType) {
            collectReferencedClasses(arrayType.getComponentType(), visited, out);
        } else if (type instanceof JavaTypeVariable<?> typeVariable) {
            for (JavaType bound : typeVariable.getBounds()) {
                collectReferencedClasses(bound, visited, out);
            }
        }
    }
}
