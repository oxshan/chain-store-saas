package com.chainstore.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AfterSaleRejectReqDTO {
    @NotBlank(message = "请填写拒绝原因")
    @Size(max = 255, message = "拒绝原因不能超过255个字符")
    private String reason;
}
