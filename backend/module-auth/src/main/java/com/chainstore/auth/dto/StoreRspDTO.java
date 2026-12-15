package com.chainstore.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 门店 / 仓库摘要。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class StoreRspDTO {

    private Long id;
    private String name;
    private String code;
    @Schema(description = "STORE / WAREHOUSE")
    private String type;
    @Schema(description = "ACTIVE / DISABLED")
    private String status;
}