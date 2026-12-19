package com.chainstore.fulfillment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 运费试算响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreightPreviewRspDTO {

    private boolean deliverable;
    private boolean freeShipping;

    @Schema(description = "运费（分）；不配送或包邮时为 0")
    private Long freightAmount;

    @Schema(description = "命中的规则：DEFAULT 默认规则 / REGION 指定地区；不配送时为 null")
    private String matchedRule;

    @Schema(description = "收货省名称")
    private String provinceName;
}
