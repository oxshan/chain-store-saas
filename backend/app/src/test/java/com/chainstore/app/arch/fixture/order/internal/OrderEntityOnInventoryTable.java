package com.chainstore.app.arch.fixture.order.internal;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;

/** 违规：订单模块的实体映射到库存模块的表。 */
@TableName("inv_sku_stock")
public class OrderEntityOnInventoryTable extends MerchantEntity {
}
