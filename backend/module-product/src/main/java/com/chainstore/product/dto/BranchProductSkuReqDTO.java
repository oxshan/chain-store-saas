package com.chainstore.product.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 门店改某个 SKU 的售价。 */
@Data
public class BranchProductSkuReqDTO {

    @NotNull(message = "请指定 SKU")
    private Long hqSkuId;

    @NotNull(message = "请填写售价")
    @Min(value = 1, message = "售价至少 0.01 元")
    @Max(value = 99999999, message = "售价不能超过 999999.99 元")
    private Long price;
}
