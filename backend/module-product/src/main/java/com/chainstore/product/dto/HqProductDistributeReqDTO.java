package com.chainstore.product.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/** 下发总部商品到分店。 */
@Data
public class HqProductDistributeReqDTO {

    @NotEmpty(message = "请选择商品")
    @Size(max = 50, message = "一次最多下发 50 个商品")
    private List<@NotNull(message = "商品 ID 不能为空") Long> hqProductIds;

    @NotEmpty(message = "请选择门店")
    @Size(max = 200, message = "一次最多下发到 200 家门店")
    private List<@NotNull(message = "门店 ID 不能为空") Long> locationIds;
}
