package com.chainstore.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 创建分包发货请求。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderShipmentCreateReqDTO {

    @NotBlank(message = "快递公司编码不能为空")
    @Size(max = 32, message = "快递公司编码最长 32 位")
    private String companyCode;

    @NotBlank(message = "运单号不能为空")
    @Size(max = 64, message = "运单号最长 64 位")
    private String waybillNo;

    @NotEmpty(message = "发货商品明细不能为空")
    private List<@Valid OrderShipmentItemReqDTO> items;
}
