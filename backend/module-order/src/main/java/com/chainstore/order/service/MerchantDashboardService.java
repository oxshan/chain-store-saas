package com.chainstore.order.service;

import com.chainstore.order.dto.MerchantDashboardOverviewRspDTO;

/** 商户后台概况首页聚合服务。 */
public interface MerchantDashboardService {

    /**
     * 获取当前员工可见门店范围内的概况首页聚合数据。
     *
     * @param locationId 可选指定门店 / 库存点 ID；越权、跨商户或不存在时按权限交集为空处理
     * @return 待处理汇总、今日概况与各门店今日订单统计
     */
    MerchantDashboardOverviewRspDTO getOverview(Long locationId);
}
