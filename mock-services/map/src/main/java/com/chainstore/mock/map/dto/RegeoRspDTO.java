package com.chainstore.mock.map.dto;

import lombok.Data;

/** 逆地理编码响应。 */
@Data
public class RegeoRspDTO {

    private String status;
    private String info;
    private String infocode;
    private RegeocodeRspDTO regeocode;
}
