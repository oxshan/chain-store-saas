package com.chainstore.auth.api;

/** 员工账号对其他模块暴露的接口。 */
public interface StaffAccountApi {

    /**
     * 在<b>当前商户上下文</b>里创建老板（role=OWNER，可访问全部库存点）。在调用方的事务里执行。
     *
     * <p>手机号已有员工账号时复用该账号（一个手机号可属于多个商户），否则新建一个未设置密码的账号。
     * 同一商户重复调用返回已有的员工 ID。
     *
     * @param phone 手机号
     * @param name  姓名；只在新建账号时使用
     * @return 商户员工 ID（auth_merchant_staff.id）
     */
    long createOwner(String phone, String name);
}
