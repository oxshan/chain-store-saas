package com.chainstore.order.bo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户后台概况首页——订单侧待处理汇总结果。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantDashboardPendingCountsBO {

    private long pendingShipmentCount;
    private long pendingPickupCount;
    private long overduePickupCount;
}
