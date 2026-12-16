package com.chainstore.order.service;

import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;

/** C 端顾客订单包裹物流轨迹查询服务（含本人与包裹归属校验）。 */
public interface MallOrderShipmentTraceService {

    /**
     * 校验店铺单归属当前登录顾客（且未软删）以及包裹属于该店铺单后，查询包裹物流状态摘要与轨迹列表。
     *
     * @param shopCode 店铺编码
     * @param shopOrderId 店铺级订单 ID
     * @param shipmentId 包裹 ID
     * @param customerId 当前登录顾客 ID
     * @param refresh 是否实时向物流服务补查并幂等入库
     * @return 包裹物流状态摘要与轨迹列表
     */
    ShipmentTraceSummaryDTO getTraces(
            String shopCode, long shopOrderId, long shipmentId, long customerId, boolean refresh);
}
