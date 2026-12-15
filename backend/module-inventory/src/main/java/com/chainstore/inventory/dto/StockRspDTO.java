package com.chainstore.inventory.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户后台库存列表项。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockRspDTO {

    @Schema(description = "库存记录 ID")
    private Long id;

    @Schema(description = "库存点 ID")
    private Long locationId;

    @Schema(description = "库存点名称（门店模块可用时补全，否则为 null）")
    private String locationName;

    @Schema(description = "SKU ID")
    private Long skuId;

    @Schema(description = "可售库存")
    private Integer available;

    @Schema(description = "低库存预警值（0 表示关闭预警）")
    private Integer warnThreshold;

    @Schema(description = "是否处于低库存预警状态")
    private Boolean lowStock;

    @Schema(description = "最后更新时间")
    private LocalDateTime updatedAt;
}
