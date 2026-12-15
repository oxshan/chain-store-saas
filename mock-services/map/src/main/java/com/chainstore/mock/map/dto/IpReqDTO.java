package com.chainstore.mock.map.dto;

import lombok.Data;

/** {@code GET /v3/ip} 的参数。 */
@Data
public class IpReqDTO {

    /** 要定位的 IP；不传取请求来源 IP */
    private String ip;
}
