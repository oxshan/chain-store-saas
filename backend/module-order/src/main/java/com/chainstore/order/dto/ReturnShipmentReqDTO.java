package com.chainstore.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ReturnShipmentReqDTO {

    @NotBlank(message = "请填写物流公司编码")
    @Size(max = 32, message = "物流公司编码不能超过32个字符")
    private String companyCode;

    @NotBlank(message = "请填写寄回运单号")
    @Size(max = 64, message = "寄回运单号不能超过64个字符")
    private String waybillNo;
}
