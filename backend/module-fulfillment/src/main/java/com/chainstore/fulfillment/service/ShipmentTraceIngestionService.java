package com.chainstore.fulfillment.service;

import com.chainstore.fulfillment.api.TrackResult;
import com.chainstore.fulfillment.model.Shipment;

/** 物流轨迹幂等入库与包裹状态同步服务（供异步回调与实时补查共用）。 */
public interface ShipmentTraceIngestionService {

    /** 仅对已经按当前租户加载的包裹预检，远程查询后入库时仍须再次核验。 */
    boolean hasUniqueWaybill(Shipment shipment, String providerCode);

    /**
     * 在当前商户上下文中，将全量轨迹幂等写入 {@code ful_shipment_trace}，同步更新 {@code ful_shipment} 的状态，
     * 并在首次进入签收态且为发货包裹时同事务发布 {@link com.chainstore.fulfillment.api.event.ShipmentSignedEvent}。
     * @return 仅当物流公司和运单号唯一匹配当前包裹并已处理时返回 true
     */
    boolean applyTrackResult(Long shipmentId, TrackResult result);
}
