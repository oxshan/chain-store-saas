package com.chainstore.mall.dto;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端定位信息（逆地理编码或 IP 定位结果，地图服务未启用时优雅降级为空字段）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallLocationHintRspDTO {

    private Boolean enabled;
    private String province;
    private String city;
    private String district;
    private String address;
    private BigDecimal lat;
    private BigDecimal lng;
}
