package com.chainstore.mock.map.dto;

import lombok.Data;

/** {@code GET /v3/geocode/geo} 的参数。必填校验按高德协议在 service 里做（返回 MISSING_REQUIRED_PARAMS）。 */
@Data
public class GeocodeReqDTO {

    /** 结构化地址，必填 */
    private String address;
    /** 指定城市：中文名、全拼或 adcode；可选 */
    private String city;
}
