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
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.ibatis.annotations.Mapper;

/**
 * 模块规则（tech-selection 第 2 节、data-model 第 0 节）。
 *
 * <p>规则按"根包"参数化：正式代码的根包是 {@code com.chainstore}，根包下第一段就是模块名
 * （{@code com.chainstore.order.internal.X} 属于 order 模块）。测试用例用另一个根包验证规则确实能抓到违规。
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

    private static final Pattern TABLE_REF = Pattern.compile(
            "\\b(?:from|join|into|update)\\s+`?([a-z_][a-z0-9_]*)`?(?:\\s*\\.\\s*`?([a-z_][a-z0-9_]*)`?)?", Pattern.CASE_INSENSITIVE);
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

    // ---------- 规则 1：模块之间只能依赖对方的 api 包 ----------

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

    /** api 包是给别的模块用的，不能反过来引用本模块的 internal。 */
    ArchRule apiDoesNotDependOnInternal() {
        return ArchRuleDefinition.noClasses().that().resideInAPackage(root + ".*.api..")
                .should().dependOnClassesThat().resideInAPackage(root + ".*.internal..")
                .allowEmptyShould(true)
                .because("api 包暴露给其他模块，不能把 internal 的类型带出去");
    }

    private boolean isApi(JavaClass target, String module) {
        String api = root + "." + module + ".api";
        return target.getPackageName().equals(api) || target.getPackageName().startsWith(api + ".");
    }

    // ---------- 规则 2：模块只能访问自己前缀的表 ----------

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
     * Mapper 的位置和 SQL：
     * <ul>
     *   <li>业务模块的 Mapper 必须放在 {@code <root>.<模块>.mapper} 包或它的子包里（CONVENTIONS 1.1）；</li>
     *   <li>过渡期：已合并的旧代码还在 {@code <root>.<模块>.internal} 包（或子包）里，重构 issue #33 完成前同样允许，
     *       #33 完成后删掉这一条，只认 mapper 包；</li>
     *   <li>其他位置一律违规；</li>
     *   <li>Mapper 注解里手写的 SQL 只能出现本模块前缀的表（XML 里的 SQL 由 ModuleBoundaryTest 另行检查）。</li>
     * </ul>
     */
    /** 类位于这个包或它的子包里（精确到包名分段，{@code x.mapper} 不匹配 {@code x.mapperfoo}）。 */
    private static boolean inPackage(JavaClass item, String pkg) {
        String actual = item.getPackageName();
        return actual.equals(pkg) || actual.startsWith(pkg + ".");
    }

    ArchRule mappersOnlyTouchOwnTables() {
        return ArchRuleDefinition.classes().that().areAnnotatedWith(Mapper.class).or().areAssignableTo(BaseMapper.class)
                .should(new ArchCondition<>("位于本模块 mapper 包（过渡期也允许旧的 internal 包）且只访问本模块前缀的表") {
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
                        if (isModule(unit) && !inPackage(item, root + "." + unit + ".mapper")
                                && !inPackage(item, root + "." + unit + ".internal")) {
                            events.add(SimpleConditionEvent.violated(item, item.getName() + " 必须放在 " + unit
                                    + ".mapper 包里（旧代码的 " + unit + ".internal 在 #33 完成前仍允许）"));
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
                .because("禁止跨模块访问表，要别的模块的数据就调用它的 api（data-model 第 0 节）");
    }

    /** 商户业务表的实体必须继承 MerchantEntity（merchantId 不参与写入），平台级表除外。 */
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

    /**
     * 从 SQL 里找出不属于指定前缀的表名（FROM / JOIN / INTO / UPDATE 后面的标识符）。
     * 用于 Mapper 注解和 XML 里手写的 SQL。
     */
    static Set<String> foreignTables(String sql, String ownPrefix) {
        String text = sql
                .replaceAll("(?s)/\\*.*?\\*/", " ")
                .replaceAll("--[^\\n]*", " ")
                .replaceAll("'(?:[^']|'')*'", "''")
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
}
