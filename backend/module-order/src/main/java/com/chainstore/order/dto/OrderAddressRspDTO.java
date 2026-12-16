package com.chainstore.order.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 订单收货地址快照。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderAddressRspDTO {

    private String name;
    private String phone;
    private String province;
    private String city;
    private String district;
    private String street;
    private String detail;
}
