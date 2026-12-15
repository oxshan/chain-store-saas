package com.chainstore.inventory.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 批量录入初始库存响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockBatchInitRspDTO {

    @Schema(description = "本次批量录入生成的单号")
    private String bizNo;

    @Schema(description = "录入条数")
    private Integer count;

    @Schema(description = "生成的库存流水")
    private List<StockLedgerRspDTO> ledgers;
}
