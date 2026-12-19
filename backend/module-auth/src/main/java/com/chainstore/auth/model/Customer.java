package com.chainstore.auth.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.auth.enums.CustomerStatus;
import com.chainstore.common.data.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 顾客（平台级，PRD R8：一个手机号一个账号，所有商户通用）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("auth_customer")
public class Customer extends BaseEntity {

    private String phone;
    private String nickname;
    private String avatarKey;
    private CustomerStatus status;
}
