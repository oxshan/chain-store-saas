package com.chainstore.fulfillment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 运费规则请求。金额单位为分；单位按件为件、按重量为克。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreightRuleReqDTO {

    /** 单条规则最大运费（分）：100 万元 */
    public static final long MAX_FEE = 100_000_000L;
    /** 首件 / 续件（克）上限：1000 吨，足够覆盖任何实际情况，同时保证计算不溢出 */
    public static final int MAX_UNIT = 1_000_000_000;

    @Schema(description = "省级编码；默认规则传空数组")
    @Size(max = 40, message = "地区过多")
    private List<@NotBlank(message = "地区编码不能为空") String> regionCodes;

    @Schema(description = "是否默认规则（适用其余地区）")
    @NotNull(message = "请指定是否默认规则")
    private Boolean isDefault;

    @Schema(description = "首件（件）/ 首重（克）；不配送时忽略")
    @Min(value = 0, message = "首件不能小于 0")
    @Max(value = MAX_UNIT, message = "首件过大")
    private Integer firstUnit;

    @Schema(description = "首件 / 首重运费（分）；不配送时忽略")
    @Min(value = 0, message = "运费不能小于 0")
    @Max(value = MAX_FEE, message = "运费过大")
    private Long firstFeeAmount;

    @Schema(description = "续件（件）/ 续重（克）；不配送时忽略")
    @Min(value = 0, message = "续件不能小于 0")
    @Max(value = MAX_UNIT, message = "续件过大")
    private Integer additionalUnit;

    @Schema(description = "续件 / 续重运费（分）；不配送时忽略")
    @Min(value = 0, message = "运费不能小于 0")
    @Max(value = MAX_FEE, message = "运费过大")
    private Long additionalFeeAmount;

    @Schema(description = "false = 这些地区不配送")
    @NotNull(message = "请指定是否配送")
    private Boolean deliverable;
}
