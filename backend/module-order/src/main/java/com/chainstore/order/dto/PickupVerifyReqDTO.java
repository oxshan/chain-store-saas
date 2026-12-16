package com.chainstore.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 确认自提核销请求。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PickupVerifyReqDTO {

    @NotBlank(message = "核销码不能为空")
    @Pattern(regexp = "^\\d{12}$", message = "核销码必须为 12 位数字")
    private String code;
}
