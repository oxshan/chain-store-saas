package com.chainstore.auth.model;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 收货地址（平台级，跟着顾客账号走，跨商户复用）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("auth_customer_address")
public class CustomerAddress extends BaseEntity {

    private Long customerId;
    private String receiverName;
    private String receiverPhone;
    private String provinceCode;
    private String cityCode;
    /** 不设区的市为 null */
    private String districtCode;
    private String detail;
    @TableField("is_default")
    private Boolean isDefault;
    @TableLogic
    private Boolean deleted;
}
