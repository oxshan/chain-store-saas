package com.chainstore.product.dto;

import com.chainstore.product.enums.ProductStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/**
 * 门店修改副本：只传要改的字段（不传 = 不改）。每个字段都必须在总部的同步策略里开放，否则整个请求被拒绝（142008）。
 * 改过的字段记为「已改」，后续总部的普通更新不再覆盖。
 */
@Data
public class BranchProductUpdateReqDTO {

    @Size(max = 128, message = "商品标题最多 128 个字")
    @Pattern(regexp = "(?s).*\\S.*", message = "商品标题不能为空")
    private String title;

    @Size(max = 255, message = "主图 key 过长")
    private String mainImageKey;

    @Size(max = 200000, message = "商品详情过长")
    private String detailHtml;

    @Min(value = 0, message = "提前预订时长不能小于 0")
    @Max(value = 43200, message = "提前预订时长最长 30 天")
    private Integer presaleLeadMinutes;

    @Schema(description = "OFF_SHELF = 本店下架；ON_SALE = 本店恢复上架（跟随总部，总部下架时不能上架）")
    private ProductStatus status;

    @Size(max = 100, message = "SKU 最多 100 个")
    private List<@Valid @NotNull(message = "SKU 不能为空") BranchProductSkuReqDTO> skus;
}
