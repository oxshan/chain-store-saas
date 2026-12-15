package com.chainstore.product.dto;

import com.chainstore.product.enums.SkuStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.LinkedHashMap;
import lombok.Data;

/** 总部商品的一个 SKU。 */
@Data
public class HqProductSkuReqDTO {

    @Schema(description = "已有 SKU 的 ID；新增的 SKU 不传")
    private Long id;

    @Schema(description = "规格，按规格项顺序，如 {\"尺寸\":\"6寸\",\"口味\":\"海盐橘子\"}；单规格商品不传或传 {}",
            example = "{\"尺寸\":\"6寸\"}")
    @Size(max = 3, message = "规格项最多 3 个")
    private LinkedHashMap<
            @NotBlank(message = "规格项名称不能为空") @Size(max = 16, message = "规格项名称最多 16 个字") String,
            @NotBlank(message = "规格值不能为空") @Size(max = 32, message = "规格值最多 32 个字")
            @Pattern(regexp = "[^/]*", message = "规格值不能包含 /") String> spec;

    @Size(max = 64, message = "SKU 编码最多 64 个字符")
    private String skuCode;

    @Schema(description = "划线价（分），0 或不传 = 无")
    @Min(value = 0, message = "划线价不能小于 0")
    @Max(value = 99999999, message = "划线价不能超过 999999.99 元")
    private Long originalPrice;

    @Schema(description = "售价（分）")
    @NotNull(message = "请填写售价")
    @Min(value = 1, message = "售价至少 0.01 元")
    @Max(value = 99999999, message = "售价不能超过 999999.99 元")
    private Long price;

    @Schema(description = "单件重量（克），按重量计运费用；默认 0")
    @Min(value = 0, message = "重量不能小于 0")
    @Max(value = 1000000, message = "重量不能超过 1000 千克")
    private Integer weightGrams;

    @Schema(description = "默认 ACTIVE；DISABLED = 停售这个规格")
    private SkuStatus status;
}
