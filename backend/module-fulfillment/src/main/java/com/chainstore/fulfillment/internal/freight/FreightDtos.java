package com.chainstore.fulfillment.internal.freight;

import com.chainstore.common.web.PageQuery;
import com.chainstore.fulfillment.api.FreightChargeType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;

/** 运费模板接口的请求与响应。金额单位都是分；单位按件为件、按重量为克。 */
public final class FreightDtos {

    /** 单条规则最大运费（分）：100 万元 */
    static final long MAX_FEE = 100_000_000L;
    /** 首件 / 续件（克）上限：1000 吨，足够覆盖任何实际情况，同时保证计算不溢出 */
    static final int MAX_UNIT = 1_000_000_000;
    static final int MAX_RULES = 50;

    private FreightDtos() {
    }

    public record TemplateRequest(
            @Schema(description = "模板名称") @NotBlank(message = "请输入模板名称") @Size(max = 64, message = "模板名称最多 64 个字") String name,
            @Schema(description = "计费方式") @NotNull(message = "请选择计费方式") FreightChargeType chargeType,
            @Schema(description = "满额包邮门槛（分），0 = 不包邮")
            @NotNull(message = "请填写包邮门槛") @Min(value = 0, message = "包邮门槛不能小于 0")
            @Max(value = 10_000_000_000L, message = "包邮门槛过大") Long freeThresholdAmount,
            @Schema(description = "运费规则：有且只有一条默认规则；不配送地区也是一条规则（deliverable=false）")
            @NotEmpty(message = "请设置运费规则") @Size(max = MAX_RULES, message = "运费规则最多 " + MAX_RULES + " 条")
            List<@Valid @NotNull(message = "运费规则不能为空") RuleRequest> rules) {
    }

    public record RuleRequest(
            @Schema(description = "省级编码；默认规则传空数组") @Size(max = 40, message = "地区过多")
            List<@NotBlank(message = "地区编码不能为空") String> regionCodes,
            @Schema(description = "是否默认规则（适用其余地区）") @NotNull(message = "请指定是否默认规则") Boolean isDefault,
            @Schema(description = "首件（件）/ 首重（克）；不配送时忽略")
            @Min(value = 0, message = "首件不能小于 0") @Max(value = MAX_UNIT, message = "首件过大") Integer firstUnit,
            @Schema(description = "首件 / 首重运费（分）；不配送时忽略")
            @Min(value = 0, message = "运费不能小于 0") @Max(value = MAX_FEE, message = "运费过大") Long firstFeeAmount,
            @Schema(description = "续件（件）/ 续重（克）；不配送时忽略")
            @Min(value = 0, message = "续件不能小于 0") @Max(value = MAX_UNIT, message = "续件过大") Integer additionalUnit,
            @Schema(description = "续件 / 续重运费（分）；不配送时忽略")
            @Min(value = 0, message = "运费不能小于 0") @Max(value = MAX_FEE, message = "运费过大") Long additionalFeeAmount,
            @Schema(description = "false = 这些地区不配送") @NotNull(message = "请指定是否配送") Boolean deliverable) {
    }

    public record RuleView(
            List<String> regionCodes,
            @Schema(description = "省份名称，顺序同 regionCodes") List<String> regionNames,
            boolean isDefault,
            int firstUnit,
            Long firstFeeAmount,
            int additionalUnit,
            Long additionalFeeAmount,
            boolean deliverable) {
    }

    public record TemplateView(
            Long id,
            String name,
            FreightChargeType chargeType,
            Long freeThresholdAmount,
            @Schema(description = "默认规则在最前，其次是可配送的指定地区，最后是不配送地区") List<RuleView> rules,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {
    }

    public record TemplateSummary(
            Long id,
            String name,
            FreightChargeType chargeType,
            Long freeThresholdAmount,
            @Schema(description = "指定地区运费的规则数（不含默认规则和不配送地区）") int regionRuleCount,
            @Schema(description = "不配送的省份数") int undeliverableProvinceCount,
            LocalDateTime updatedAt) {
    }

    /** 列表查询：sort 白名单 updatedAt、id，默认按更新时间倒序。 */
    public static class ListQuery extends PageQuery {
    }

    public record PreviewRequest(
            @Schema(description = "已保存的模板 ID；与 template 二选一") Long templateId,
            @Schema(description = "编辑中（未保存）的模板内容；与 templateId 二选一") @Valid TemplateRequest template,
            @Schema(description = "收货省编码", example = "330000") @NotBlank(message = "请选择收货省份") String provinceCode,
            @Schema(description = "件数") @NotNull(message = "请填写件数") @Min(value = 1, message = "件数至少为 1")
            @Max(value = 100_000, message = "件数过大") Integer quantity,
            @Schema(description = "总重量（克），按重量计费时使用") @Min(value = 0, message = "重量不能小于 0")
            @Max(value = 1_000_000_000, message = "重量过大") Long weightGrams,
            @Schema(description = "商品金额（分），用于判断满额包邮") @Min(value = 0, message = "商品金额不能小于 0")
            @Max(value = 10_000_000_000L, message = "商品金额过大") Long goodsAmount) {
    }

    public record PreviewView(
            boolean deliverable,
            boolean freeShipping,
            @Schema(description = "运费（分）；不配送或包邮时为 0") Long freightAmount,
            @Schema(description = "命中的规则：DEFAULT 默认规则 / REGION 指定地区；不配送时为 null") String matchedRule,
            @Schema(description = "收货省名称") String provinceName) {
    }
}
