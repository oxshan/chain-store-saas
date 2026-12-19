package com.chainstore.fulfillment.dto;

import com.chainstore.fulfillment.api.FreightChargeType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 运费模板新建 / 更新请求。金额单位都是分；单位按件为件、按重量为克。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreightTemplateSaveReqDTO {

    public static final int MAX_RULES = 50;

    @Schema(description = "模板名称")
    @NotBlank(message = "请输入模板名称")
    @Size(max = 64, message = "模板名称最多 64 个字")
    private String name;

    @Schema(description = "计费方式")
    @NotNull(message = "请选择计费方式")
    private FreightChargeType chargeType;

    @Schema(description = "满额包邮门槛（分），0 = 不包邮")
    @NotNull(message = "请填写包邮门槛")
    @Min(value = 0, message = "包邮门槛不能小于 0")
    @Max(value = 10_000_000_000L, message = "包邮门槛过大")
    private Long freeThresholdAmount;

    @Schema(description = "运费规则：有且只有一条默认规则；不配送地区也是一条规则（deliverable=false）")
    @NotEmpty(message = "请设置运费规则")
    @Size(max = MAX_RULES, message = "运费规则最多 " + MAX_RULES + " 条")
    private List<@Valid @NotNull(message = "运费规则不能为空") FreightRuleReqDTO> rules;
}
