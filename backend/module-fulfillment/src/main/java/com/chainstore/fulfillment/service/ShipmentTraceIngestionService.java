package com.chainstore.fulfillment.service;

import com.chainstore.fulfillment.api.TrackResult;

/** 物流轨迹幂等入库与包裹状态同步服务（供异步回调与实时补查共用）。 */
public interface ShipmentTraceIngestionService {

    /**
     * 在当前商户上下文中，将全量轨迹幂等写入 {@code ful_shipment_trace}，同步更新 {@code ful_shipment} 的状态，
     * 并在首次进入签收态且为发货包裹时同事务发布 {@link com.chainstore.fulfillment.api.event.ShipmentSignedEvent}。
     */
    void applyTrackResult(Long shipmentId, TrackResult result);
}
