package com.chainstore.inventory.dto;

import com.chainstore.common.web.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 商户后台库存列表筛选条件（页码分页）。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class StockPageReqDTO extends PageQuery {

    @Schema(description = "库存点 ID；老板 / 管理员可不传查全部，店长 / 店员仅能查有权限门店")
    private Long locationId;

    @Schema(description = "SKU ID")
    private Long skuId;

    @Schema(description = "只看低库存预警（warnThreshold > 0 且 available <= warnThreshold）")
    private Boolean lowStockOnly;
}
