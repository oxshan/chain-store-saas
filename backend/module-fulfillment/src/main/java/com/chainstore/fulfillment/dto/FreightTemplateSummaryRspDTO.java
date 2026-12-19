package com.chainstore.fulfillment.dto;

import com.chainstore.fulfillment.api.FreightChargeType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 运费模板列表项摘要响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreightTemplateSummaryRspDTO {

    private Long id;
    private String name;
    private FreightChargeType chargeType;
    private Long freeThresholdAmount;

    @Schema(description = "指定地区运费的规则数（不含默认规则和不配送地区）")
    private int regionRuleCount;

    @Schema(description = "不配送的省份数")
    private int undeliverableProvinceCount;

    private LocalDateTime updatedAt;
}
