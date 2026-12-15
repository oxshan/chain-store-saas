package com.chainstore.auth.internal;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;

/** 商户员工：账号在某个商户里的身份与角色。 */
@TableName("auth_merchant_staff")
public class MerchantStaff extends MerchantEntity {

    private Long accountId;
    /** OWNER / ADMIN / STORE_MANAGER / CLERK */
    private String role;
    private Boolean allLocations;
    private String status;
    @TableLogic
    private Boolean deleted;

    public Long getAccountId() {
        return accountId;
    }

    public void setAccountId(Long accountId) {
        this.accountId = accountId;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public Boolean getAllLocations() {
        return allLocations;
    }

    public void setAllLocations(Boolean allLocations) {
        this.allLocations = allLocations;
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
