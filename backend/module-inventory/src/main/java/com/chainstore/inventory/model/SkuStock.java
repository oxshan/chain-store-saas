package com.chainstore.inventory.model;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.chainstore.common.data.MerchantEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 库存点 SKU 库存（{@code inv_sku_stock}，商户业务表）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("inv_sku_stock")
public class SkuStock extends MerchantEntity {

    /** 库存点 ID（门店或总部仓） */
    private Long locationId;

    /** SKU ID（独立库存为门店副本 SKU，共享库存为总部 SKU） */
    private Long skuId;

    /** 可售库存 */
    private Integer available;

    /** 低库存预警值（0 表示关闭预警） */
    private Integer warnThreshold;

    @Version
    private Integer version;

    @TableLogic
    private Boolean deleted;
}
