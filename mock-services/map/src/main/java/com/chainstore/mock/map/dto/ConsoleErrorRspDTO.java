package com.chainstore.mock.map.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 网页接口的错误：{@code {"message":"…"}}。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ConsoleErrorRspDTO {

    private String message;
}
