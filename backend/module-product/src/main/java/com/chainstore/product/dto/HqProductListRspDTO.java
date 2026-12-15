package com.chainstore.product.dto;

import com.chainstore.product.api.dto.FulfillmentType;
import com.chainstore.product.enums.ProductStatus;
import java.time.LocalDateTime;
import lombok.Data;

/** 总部商品列表的一行（后台商品库）。 */
@Data
public class HqProductListRspDTO {

    private Long id;
    private String title;
    private String mainImageUrl;
    private Long categoryId;
    /** 分类名称（二级分类为「一级 / 二级」）；分类已删除时为空串 */
    private String categoryName;
    /** 启用 SKU 的最低售价（分）；没有启用的 SKU 时为 0 */
    private Long minPrice;
    /** 启用 SKU 的最高售价（分） */
    private Long maxPrice;
    /** 启用的 SKU 数 */
    private Integer activeSkuCount;
    /** 规格摘要，如「尺寸 3 · 口味 2」；单规格为空串 */
    private String specSummary;
    private FulfillmentType fulfillmentType;
    private Integer presaleLeadMinutes;
    private ProductStatus status;
    private Integer sort;
    private LocalDateTime updatedAt;
    /** 已下发的门店数 */
    private Integer distributedCount = 0;
    /** 待同步的门店数 */
    private Integer syncPendingCount = 0;
    /** 同步失败的门店数 */
    private Integer syncFailedCount = 0;
}
