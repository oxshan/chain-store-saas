package com.chainstore.auth.model;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.auth.api.StaffRole;
import com.chainstore.auth.enums.StaffStatus;
import com.chainstore.common.data.MerchantEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 商户员工（auth_merchant_staff）：账号在某个商户里的身份与角色。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("auth_merchant_staff")
public class MerchantStaff extends MerchantEntity {

    private Long accountId;
    private StaffRole role;
    /** 可访问全部库存点（老板、管理员） */
    private Boolean allLocations;
    private StaffStatus status;
    @TableLogic
    private Boolean deleted;
}
