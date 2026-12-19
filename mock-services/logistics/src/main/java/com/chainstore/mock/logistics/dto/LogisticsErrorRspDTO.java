package com.chainstore.mock.logistics.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** JSON 接口错误响应。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LogisticsErrorRspDTO {

    private String code;
    private String message;
}
