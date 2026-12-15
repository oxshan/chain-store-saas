package com.chainstore.inventory.dto;

import com.chainstore.common.web.PageQuery;
import com.chainstore.inventory.api.dto.StockBizType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 商户后台库存流水筛选条件（页码分页）。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class StockLedgerPageReqDTO extends PageQuery {

    @Schema(description = "库存点 ID")
    private Long locationId;

    @Schema(description = "SKU ID")
    private Long skuId;

    @Schema(description = "业务类型")
    private StockBizType bizType;

    @Schema(description = "业务单号（精确匹配）")
    private String bizNo;

    @Schema(description = "开始时间（含），ISO 8601 格式", example = "2026-12-15T00:00:00+08:00")
    private String startAt;

    @Schema(description = "结束时间（含），ISO 8601 格式", example = "2026-12-15T23:59:59+08:00")
    private String endAt;

    public void setBizNo(String bizNo) {
        this.bizNo = bizNo == null || bizNo.isBlank() ? null : bizNo.trim();
    }
}
