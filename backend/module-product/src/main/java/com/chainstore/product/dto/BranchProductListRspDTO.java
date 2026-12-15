package com.chainstore.product.dto;

import com.chainstore.product.enums.ProductStatus;
import com.chainstore.product.enums.SyncStatus;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 门店商品列表的一行。 */
@Data
public class BranchProductListRspDTO {

    /** 门店副本 ID */
    private Long id;
    private Long hqProductId;
    private Long locationId;
    private String title;
    private String mainImageUrl;
    private String categoryName;
    /** 本店启用 SKU 的最低 / 最高售价（分） */
    private Long minPrice;
    private Long maxPrice;
    /** 总部启用 SKU 的最低 / 最高售价（分） */
    private Long hqMinPrice;
    private Long hqMaxPrice;
    /** 本店上下架 */
    private ProductStatus status;
    /** 总部上下架 */
    private ProductStatus hqStatus;
    /** 顾客能否购买：总部上架且本店上架 */
    private Boolean onSale;
    /** 本店改过的字段（策略字段名，去重） */
    private List<String> overriddenFields = new ArrayList<>();
    private SyncStatus syncStatus;
    private LocalDateTime updatedAt;
}
