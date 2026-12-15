package com.chainstore.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class SelectMerchantReqDTO {

    @NotBlank(message = "登录已过期，请重新登录")
    private String ticket;

    @NotNull(message = "请选择商户")
    private Long merchantId;
}