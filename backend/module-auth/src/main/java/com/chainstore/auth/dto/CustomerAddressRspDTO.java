package com.chainstore.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 收货地址响应。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CustomerAddressRspDTO {

    private Long id;
    private String receiverName;
    private String receiverPhone;
    private String provinceCode;
    private String provinceName;
    private String cityCode;
    private String cityName;
    private String districtCode;
    private String districtName;
    private String detail;
    private Boolean isDefault;
}
