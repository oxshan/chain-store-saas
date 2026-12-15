package com.chainstore.product.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 商品同步字段策略（prd_sync_policy，每商户一份）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("prd_sync_policy")
public class SyncPolicy extends MerchantEntity {

    /** 门店可改字段（JSON 数组） */
    private String branchEditableFields;
    private Boolean autoDistributeNew;
}
