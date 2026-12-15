package com.chainstore.store.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/** 保存门店自提时段规则入参（全量覆盖该门店的规则）。 */
@Data
public class PickupSlotRulesSaveReqDTO {

    @Schema(description = "自提时段规则列表，空列表表示清空规则")
    @NotNull(message = "规则列表不能为空")
    @Size(max = 50, message = "最多配置 50 条时段规则")
    @Valid
    private List<PickupSlotRuleItemReqDTO> rules;
}
