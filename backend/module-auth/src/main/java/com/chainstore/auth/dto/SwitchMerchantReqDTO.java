package com.chainstore.auth.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class SwitchMerchantReqDTO {

    @NotNull(message = "请选择商户")
    private Long merchantId;
}