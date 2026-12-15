package com.chainstore.auth.service;

import com.chainstore.auth.model.StaffAccount;

/** 员工账号（平台级，一个手机号一个）：查找、新建、商户开通时创建老板。 */
public interface StaffAccountService {

    /** 按手机号查账号；没有返回 null。 */
    StaffAccount findByPhone(String phone);

    /**
     * 按手机号找到账号，没有就新建一个未设置密码的账号。已有账号时不改它的姓名。
     * 并发新建时靠唯一索引 uk_phone 兜底后重新查，所以不要在长事务里调用。
     *
     * @return 账号 ID
     */
    long findOrCreate(String phone, String name);

    /**
     * 在当前商户上下文里创建老板（OWNER，可访问全部库存点）。同一商户重复调用返回已有的员工 ID。
     *
     * @return 商户员工 ID
     */
    long createOwner(String phone, String name);
}
