package com.chainstore.inventory.dto;

import com.chainstore.inventory.api.dto.StockBizType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 库存流水列表项。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockLedgerRspDTO {

    @Schema(description = "流水 ID")
    private Long id;

    @Schema(description = "库存点 ID")
    private Long locationId;

    @Schema(description = "库存点名称（门店模块可用时补全，否则为 null）")
    private String locationName;

    @Schema(description = "SKU ID")
    private Long skuId;

    @Schema(description = "变动数量（正入负出）")
    private Integer changeQty;

    @Schema(description = "变动后可售余额")
    private Integer balanceAfter;

    @Schema(description = "业务类型")
    private StockBizType bizType;

    @Schema(description = "业务单号")
    private String bizNo;

    @Schema(description = "变动原因")
    private String reason;

    @Schema(description = "操作员工 ID（系统操作为 null）")
    private Long operatorId;

    @Schema(description = "操作时间")
    private LocalDateTime createdAt;
}
