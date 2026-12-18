package com.chainstore.order.bo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户后台概况首页——今日已支付订单汇总结果。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantDashboardTodaySummaryBO {

    private long orderCount;
    private long paidAmount;
}
