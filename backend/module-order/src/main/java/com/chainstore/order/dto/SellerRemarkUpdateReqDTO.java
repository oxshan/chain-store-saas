package com.chainstore.order.dto;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 修改卖家备注请求。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SellerRemarkUpdateReqDTO {

    @Size(max = 255, message = "卖家备注不能超过 255 个字符")
    private String sellerRemark;
}
