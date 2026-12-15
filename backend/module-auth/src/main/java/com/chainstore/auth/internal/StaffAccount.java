package com.chainstore.auth.internal;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.BaseEntity;

/** 员工账号（平台级：一个手机号一个账号，可属于多个商户）。 */
@TableName("auth_staff_account")
public class StaffAccount extends BaseEntity {

    private String phone;
    /** bcrypt；null = 尚未设置密码 */
    private String passwordHash;
    private String name;
    private String status;
    @TableLogic
    private Boolean deleted;

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Boolean getDeleted() {
        return deleted;
    }

    public void setDeleted(Boolean deleted) {
        this.deleted = deleted;
    }
}
