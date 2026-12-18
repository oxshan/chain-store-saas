package com.chainstore.order.bo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户后台概况首页——按门店分组的今日已支付订单统计结果。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantDashboardStoreOrderStatBO {

    private Long locationId;
    private long orderCount;
    private long paidAmount;
}
