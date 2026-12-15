package com.chainstore.auth.internal.staff;

import static com.chainstore.auth.api.StaffRole.ADMIN;
import static com.chainstore.auth.api.StaffRole.CLERK;
import static com.chainstore.auth.api.StaffRole.OWNER;
import static com.chainstore.auth.api.StaffRole.STORE_MANAGER;

import com.chainstore.auth.api.StaffRole;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 权限点与角色 → 权限点的映射（第一期写死在代码里，不做自定义角色）。
 *
 * <p>Controller 上用 {@code @RequirePermission("member:adjust-points")} 声明；用到的权限点必须在这里登记，否则启动失败。
 * 前端按 {@code GET /me/context} 返回的权限点渲染菜单和按钮（有 view 没有 edit = 只读）。
 *
 * <p>PRD 4.1「店长权限边界」：会员、积分调整、优惠券与满减、店铺设置仅老板和总部管理员可操作；店长对会员和营销只读；
 * 店长可管理本店的价格与上下架、库存、订单、核销、售后、店员。
 */
public enum Permission {

    DASHBOARD_VIEW("dashboard:view", "查看概况", OWNER, ADMIN, STORE_MANAGER, CLERK),

    STORE_VIEW("store:view", "查看门店", OWNER, ADMIN, STORE_MANAGER, CLERK),
    STORE_EDIT("store:edit", "新增 / 编辑 / 停用门店与仓库", OWNER, ADMIN),
    STORE_PICKUP_SETTINGS("store:pickup-settings", "设置本店自提时段与不可预约日期", OWNER, ADMIN, STORE_MANAGER),

    STAFF_VIEW("staff:view", "查看员工", OWNER, ADMIN, STORE_MANAGER),
    /** 店长只能管理本店店员、只能分配店员角色（由员工服务校验） */
    STAFF_MANAGE("staff:manage", "新增 / 编辑 / 停用员工", OWNER, ADMIN, STORE_MANAGER),

    PRODUCT_VIEW("product:view", "查看商品", OWNER, ADMIN, STORE_MANAGER, CLERK),
    PRODUCT_EDIT("product:edit", "维护总部商品、分类与下发", OWNER, ADMIN),
    PRODUCT_STORE_EDIT("product:store-edit", "修改本店商品价格与上下架", OWNER, ADMIN, STORE_MANAGER),

    INVENTORY_VIEW("inventory:view", "查看库存", OWNER, ADMIN, STORE_MANAGER, CLERK),
    INVENTORY_EDIT("inventory:edit", "入库 / 调整库存", OWNER, ADMIN, STORE_MANAGER),

    ORDER_VIEW("order:view", "查看订单", OWNER, ADMIN, STORE_MANAGER, CLERK),
    ORDER_MANAGE("order:manage", "发货 / 取消订单", OWNER, ADMIN, STORE_MANAGER),
    PICKUP_VERIFY("pickup:verify", "自提核销", OWNER, ADMIN, STORE_MANAGER, CLERK),
    AFTER_SALE_VIEW("after-sale:view", "查看售后", OWNER, ADMIN, STORE_MANAGER),
    AFTER_SALE_MANAGE("after-sale:manage", "处理售后", OWNER, ADMIN, STORE_MANAGER),

    MEMBER_VIEW("member:view", "查看会员", OWNER, ADMIN, STORE_MANAGER),
    MEMBER_EDIT("member:edit", "编辑会员", OWNER, ADMIN),
    MEMBER_ADJUST_POINTS("member:adjust-points", "调整积分", OWNER, ADMIN),

    MARKETING_VIEW("marketing:view", "查看优惠券与满减", OWNER, ADMIN, STORE_MANAGER),
    MARKETING_EDIT("marketing:edit", "新建 / 编辑优惠券与满减", OWNER, ADMIN),

    SHOP_SETTINGS_VIEW("shop-settings:view", "查看店铺设置", OWNER, ADMIN, STORE_MANAGER),
    SHOP_SETTINGS_EDIT("shop-settings:edit", "修改店铺设置", OWNER, ADMIN),
    DECORATION_EDIT("decoration:edit", "店铺装修", OWNER, ADMIN);

    private static final Map<String, Permission> BY_CODE =
            Arrays.stream(values()).collect(Collectors.toUnmodifiableMap(Permission::code, Function.identity()));

    private final String code;
    private final String label;
    private final Set<StaffRole> roles;

    Permission(String code, String label, StaffRole... roles) {
        this.code = code;
        this.label = label;
        this.roles = EnumSet.copyOf(Arrays.asList(roles));
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    public static boolean isKnown(String code) {
        return BY_CODE.containsKey(code);
    }

    /** 角色拥有的权限点（按字母序）。 */
    public static Set<String> codesOf(StaffRole role) {
        Set<String> codes = new TreeSet<>();
        for (Permission permission : values()) {
            if (permission.roles.contains(role)) {
                codes.add(permission.code);
            }
        }
        return codes;
    }
}
