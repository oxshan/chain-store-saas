package com.chainstore.fulfillment.service;

import com.chainstore.fulfillment.api.event.ShipmentCreatedEvent;

/** 包裹创建后的物流轨迹订阅服务。 */
public interface ShipmentTrackSubscribeService {

    /**
     * 处理包裹创建事件，向物流服务订阅运单并标记 {@code ful_shipment.track_subscribed = 1}。
     * 已订阅的包裹幂等跳过；外部订阅失败时抛出 {@link com.chainstore.fulfillment.api.LogisticsTrackException} 触发重试。
     */
    void handleShipmentCreated(ShipmentCreatedEvent event);
}
