package com.chainstore.order.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

@Data
@EqualsAndHashCode(callSuper = true)
@ToString(onlyExplicitlyIncluded = true)
@TableName("ord_order_address")
public class OrderAddress extends MerchantEntity {

    private Long orderId;
    private String addressType;
    private String name;
    private String phone;
    private String provinceCode;
    private String cityCode;
    private String districtCode;
    private String province;
    private String city;
    private String district;
    private String street;
    private String detail;
}
