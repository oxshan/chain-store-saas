package com.chainstore.marketing.dto;

import com.chainstore.marketing.enums.ScopeType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Data;

@Data
@Schema(description = "新建 / 编辑满减活动请求")
public class FullReductionSaveReqDTO {

    @NotBlank(message = "活动名称不能为空")
    @Size(max = 64, message = "活动名称不能超过 64 个字符")
    @Schema(description = "活动名称")
    private String name;

    @NotEmpty(message = "满减阶梯不能为空")
    @Valid
    @Schema(description = "满减阶梯列表")
    private List<FullReductionTierDTO> tiers;

    @NotNull(message = "适用门店范围不能为空")
    @Schema(description = "ALL / SPECIFIED")
    private ScopeType storeScope;

    @Schema(description = "指定门店 ID 列表（storeScope=SPECIFIED 时必填）")
    private List<Long> storeIds;

    @NotNull(message = "适用商品范围不能为空")
    @Schema(description = "ALL / SPECIFIED")
    private ScopeType productScope;

    @Schema(description = "指定总部商品 ID 列表（productScope=SPECIFIED 时必填）")
    private List<Long> productIds;

    @NotNull(message = "活动开始时间不能为空")
    @Schema(description = "活动开始时间")
    private LocalDateTime startAt;

    @NotNull(message = "活动结束时间不能为空")
    @Schema(description = "活动结束时间")
    private LocalDateTime endAt;
}
