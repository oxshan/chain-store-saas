package com.chainstore.auth.model;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.auth.enums.StaffStatus;
import com.chainstore.common.data.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 员工账号（auth_staff_account，平台级：一个手机号一个账号，可属于多个商户）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("auth_staff_account")
public class StaffAccount extends BaseEntity {

    private String phone;
    /** bcrypt；null = 尚未设置密码（入驻审核通过时创建的老板账号） */
    private String passwordHash;
    private String name;
    private StaffStatus status;
    @TableLogic
    private Boolean deleted;
}
