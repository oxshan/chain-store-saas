package com.chainstore.fulfillment.dto;

import com.chainstore.fulfillment.api.FreightChargeType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 运费模板详情响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreightTemplateRspDTO {

    private Long id;
    private String name;
    private FreightChargeType chargeType;
    private Long freeThresholdAmount;

    @Schema(description = "默认规则在最前，其次是可配送的指定地区，最后是不配送地区")
    private List<FreightRuleRspDTO> rules;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
