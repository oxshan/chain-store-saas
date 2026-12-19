package com.chainstore.fulfillment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 物流公司响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LogisticsCompanyRspDTO {

    @Schema(description = "本系统编码，发货时提交它", example = "SF")
    private String code;

    @Schema(description = "名称", example = "顺丰速运")
    private String name;

    @Schema(description = "快递 100 公司编码", example = "shunfeng")
    private String providerCode;
}
