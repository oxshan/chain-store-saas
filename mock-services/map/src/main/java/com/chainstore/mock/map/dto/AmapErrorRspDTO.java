package com.chainstore.mock.map.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 失败响应：{@code {"status":"0","info":"INVALID_USER_KEY","infocode":"10001"}}。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AmapErrorRspDTO {

    private String status;
    private String info;
    private String infocode;
}
