package com.chainstore.order.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户后台概况首页聚合响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantDashboardOverviewRspDTO {

    @Schema(description = "今日待处理汇总")
    private MerchantDashboardPendingRspDTO pending;

    @Schema(description = "今日概况汇总")
    private MerchantDashboardTodayRspDTO today;

    @Schema(description = "当前员工可见门店的今日订单统计（无单可见门店补零，按 orderCount 倒序、locationId 升序）")
    private List<MerchantDashboardStoreOrderRspDTO> storeOrders;
}
