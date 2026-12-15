package com.chainstore.product.model;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.product.enums.OwnerType;
import com.chainstore.product.enums.SkuStatus;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** SKU（prd_sku）：总部 SKU 和门店副本 SKU 同表存储。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("prd_sku")
public class Sku extends MerchantEntity {

    private Long productId;
    private OwnerType ownerType;
    private Long locationId;
    /** BRANCH 指向总部 SKU；HQ 为 0 */
    private Long sourceSkuId;
    /** 规格 JSON 对象，单规格为 {} */
    private String specJson;
    private String specText;
    private String skuCode;
    /** 划线价（分），0 = 无 */
    private Long originalPrice;
    /** 售价（分） */
    private Long price;
    private Integer weightGrams;
    private SkuStatus status;
    @TableLogic
    private Boolean deleted;

    /** 总部 SKU ID：总部 SKU 是自己，副本是来源 SKU。 */
    public long hqSkuId() {
        return ownerType == OwnerType.HQ ? getId() : sourceSkuId;
    }
}
