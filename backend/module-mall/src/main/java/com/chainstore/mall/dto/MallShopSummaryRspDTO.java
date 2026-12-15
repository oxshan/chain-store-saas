package com.chainstore.mall.dto;

import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.InventoryMode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端店铺摘要与能力配置。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallShopSummaryRspDTO {

    private String shopCode;
    private String name;
    private BusinessMode businessMode;
    private InventoryMode inventoryMode;
    private Boolean expressEnabled;
    private Boolean pickupEnabled;
    private String notice;
    /** 是否要求进店先选门店（只开自提，或连锁独立库存有多家门店） */
    private Boolean requireStoreSelection;
    /** 是否隐藏选门店入口（只开快递且单店/共享库存） */
    private Boolean hideStoreSelector;
    /** 默认门店（自动解析出的首家营业门店，无门店时为 null） */
    private MallStoreBriefRspDTO defaultStore;
}
