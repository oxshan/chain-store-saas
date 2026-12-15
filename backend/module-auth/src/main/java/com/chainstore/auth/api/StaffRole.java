package com.chainstore.auth.api;

/** 商户内的员工角色（PRD M1）。第一期角色固定，不做自定义角色。 */
public enum StaffRole {

    /** 老板：入驻审核通过时创建，每个商户一个，可访问全部门店 */
    OWNER("老板"),
    /** 总部管理员：除老板账号本身外与老板相同，可访问全部门店 */
    ADMIN("管理员"),
    /** 店长：只能访问分配的门店；会员、营销、店铺设置只读 */
    STORE_MANAGER("店长"),
    /** 店员：只能访问分配的门店；订单、核销 */
    CLERK("店员");

    private final String label;

    StaffRole(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 老板和管理员可访问全部库存点（auth_merchant_staff.all_locations = 1）。 */
    public boolean allLocations() {
        return this == OWNER || this == ADMIN;
    }
}
