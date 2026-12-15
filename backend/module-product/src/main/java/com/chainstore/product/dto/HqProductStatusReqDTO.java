package com.chainstore.product.dto;

import com.chainstore.product.enums.ProductStatus;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/** 批量上下架总部商品。 */
@Data
public class HqProductStatusReqDTO {

    @NotEmpty(message = "请选择商品")
    @Size(max = 100, message = "一次最多 100 个商品")
    private List<@NotNull(message = "商品 ID 不能为空") Long> ids;

    @NotNull(message = "请选择上架或下架")
    private ProductStatus status;
}
