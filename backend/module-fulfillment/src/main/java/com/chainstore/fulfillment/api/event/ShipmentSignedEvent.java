package com.chainstore.fulfillment.api.event;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 发货包裹首次签收领域事件（经 {@code sys_mq_outbox} 发布，由订单模块单向消费触发自动确认收货倒计时缩短）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShipmentSignedEvent {

    public static final String TOPIC = "shipment-signed";

    private String eventId;
    private Long merchantId;
    private Long shipmentId;
    private Long shopOrderId;
    private LocalDateTime signedAt;
}
