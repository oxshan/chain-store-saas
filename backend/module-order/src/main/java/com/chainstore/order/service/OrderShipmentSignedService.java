package com.chainstore.order.service;

import com.chainstore.fulfillment.api.event.ShipmentSignedEvent;

/**
 * 包裹首次签收事件处理服务（消费 {@code shipment-signed} 事件，触发自动确认收货倒计时缩短）。
 */
public interface OrderShipmentSignedService {

    /**
     * 切入事件对应的商户上下文，在店铺单全部 {@code DELIVERY} 包裹均已签收时缩短自动确认截止时间。
     *
     * @param event 包裹签收事件
     * @return 本次是否实际缩短了截止时间（未全签收、无效事件或已处理时幂等返回 {@code false}）
     */
    boolean handleShipmentSigned(ShipmentSignedEvent event);
}
