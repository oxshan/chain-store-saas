package com.chainstore.auth.internal.customer;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.BaseEntity;

/** 顾客（平台级，PRD R8：一个手机号一个账号，所有商户通用）。 */
@TableName("auth_customer")
public class Customer extends BaseEntity {

    private String phone;
    private String nickname;
    private String avatarKey;
    private CustomerStatus status;

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getNickname() {
        return nickname;
    }

    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    public String getAvatarKey() {
        return avatarKey;
    }

    public void setAvatarKey(String avatarKey) {
        this.avatarKey = avatarKey;
    }

    public CustomerStatus getStatus() {
        return status;
    }

    public void setStatus(CustomerStatus status) {
        this.status = status;
    }
}
