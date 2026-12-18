package com.chainstore.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AfterSaleApproveReqDTO {
    @NotBlank(message = "请填写退货地址")
    @Size(max = 255, message = "退货地址不能超过255个字符")
    private String returnAddress;
}
