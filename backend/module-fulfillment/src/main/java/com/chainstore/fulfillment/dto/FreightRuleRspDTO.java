package com.chainstore.fulfillment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 运费规则响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreightRuleRspDTO {

    private List<String> regionCodes;

    @Schema(description = "省份名称，顺序同 regionCodes")
    private List<String> regionNames;

    private Boolean isDefault;
    private int firstUnit;
    private Long firstFeeAmount;
    private int additionalUnit;
    private Long additionalFeeAmount;
    private boolean deliverable;
}
