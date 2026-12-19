package com.chainstore.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 顾客登录响应。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CustomerLoginRspDTO {

    @Schema(description = "顾客 token；与商户无关，在所有店铺通用")
    private String token;
    private CustomerRspDTO customer;
}
