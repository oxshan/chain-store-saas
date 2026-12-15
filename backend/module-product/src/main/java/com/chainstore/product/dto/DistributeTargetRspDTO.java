package com.chainstore.product.dto;

import com.chainstore.store.api.dto.ProductSyncMode;
import lombok.Data;

/** 可以接收下发的分店。 */
@Data
public class DistributeTargetRspDTO {

    private Long locationId;
    private String name;
    private String code;
    /** AUTO = 总部更新自动同步；MANUAL = 门店确认后同步 */
    private ProductSyncMode productSyncMode;
    /** 已下发到这家门店的商品数 */
    private Integer distributedCount;
}
