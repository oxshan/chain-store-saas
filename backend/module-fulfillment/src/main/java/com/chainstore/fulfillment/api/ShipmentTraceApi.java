package com.chainstore.fulfillment.api;

import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;

/**
 * 物流轨迹查询跨模块契约（供商户后台及订单模块在完成归属校验后查询包裹轨迹）。
 *
 * <p>调用方须确保当前线程已设置 {@code MerchantContext}；C 端订单详情接入时须由订单模块先校验 {@code shopOrderId} 与
 * {@code customerId} 的本人归属后再调用本契约。
 */
public interface ShipmentTraceApi {

    /** 查询指定包裹已入库的物流状态摘要与按 {@code trace_time DESC} 排序的轨迹列表。 */
    ShipmentTraceSummaryDTO getTracesByShipmentId(long shipmentId);

    /** 实时向物流服务补查并幂等入库后，返回最新物流状态摘要与轨迹列表。 */
    ShipmentTraceSummaryDTO refreshAndListTraces(long shipmentId);
}
