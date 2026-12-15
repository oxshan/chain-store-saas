package com.chainstore.product.dto;

import com.chainstore.product.api.dto.OptionType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/** 加购项（蜡烛、生日牌文字等，不加价）。 */
@Data
public class HqProductOptionReqDTO {

    @Schema(description = "已有加购项的 ID；新增的不传")
    private Long id;

    @NotBlank(message = "请填写加购项名称")
    @Size(max = 32, message = "加购项名称最多 32 个字")
    private String name;

    @NotNull(message = "请选择加购项类型")
    private OptionType type;

    @NotNull(message = "请选择是否必填")
    private Boolean required;

    @Schema(description = "SELECT 的可选值；TEXT 忽略")
    @Size(max = 20, message = "可选值最多 20 个")
    private List<@NotBlank(message = "可选值不能为空") @Size(max = 32, message = "可选值最多 32 个字") String> choices;
}
