package com.chainstore.order.service.impl;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.event.ShipmentSignedEvent;
import com.chainstore.order.service.OrderAutoConfirmService;
import com.chainstore.order.service.OrderShipmentSignedService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 包裹首次签收事件处理服务实现。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderShipmentSignedServiceImpl implements OrderShipmentSignedService {

    private final OrderAutoConfirmService orderAutoConfirmService;

    @Override
    public boolean handleShipmentSigned(ShipmentSignedEvent event) {
        if (event == null || event.getMerchantId() == null || event.getShopOrderId() == null) {
            log.warn("忽略无效的 shipment-signed 事件: {}", event);
            return false;
        }
        return MerchantContext.callAs(
                event.getMerchantId(),
                () -> orderAutoConfirmService.shortenConfirmDeadlineOnAllSigned(event.getShopOrderId()));
    }
}
