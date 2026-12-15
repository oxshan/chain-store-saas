package com.chainstore.app.arch.fixture.inventory.internal;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.BaseEntity;

/** 违规：商户业务表的实体没有继承 MerchantEntity。 */
@TableName("inv_sku_stock")
public class StockEntityWithoutMerchantBase extends BaseEntity {
    private Long merchantId;

    public Long getMerchantId() {
        return merchantId;
    }
}
