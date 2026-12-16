package com.chainstore.fulfillment.service.impl;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.LogisticsTracker;
import com.chainstore.fulfillment.api.TrackSubscription;
import com.chainstore.fulfillment.api.event.ShipmentCreatedEvent;
import com.chainstore.fulfillment.internal.logistics.LogisticsCompany;
import com.chainstore.fulfillment.mapper.LogisticsCompanyQueryMapper;
import com.chainstore.fulfillment.mapper.ShipmentMapper;
import com.chainstore.fulfillment.model.Shipment;
import com.chainstore.fulfillment.service.ShipmentTrackSubscribeService;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 包裹创建后向物流服务订阅运单的实现。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ShipmentTrackSubscribeServiceImpl implements ShipmentTrackSubscribeService {

    private final ShipmentMapper shipmentMapper;
    private final LogisticsCompanyQueryMapper logisticsCompanyQueryMapper;
    private final LogisticsTracker logisticsTracker;
    private final Clock clock;

    @Override
    public void handleShipmentCreated(ShipmentCreatedEvent event) {
        if (event == null || event.getMerchantId() == null || event.getShipmentId() == null) {
            log.warn("忽略缺少 merchantId 或 shipmentId 的包裹创建事件: {}", event);
            return;
        }
        MerchantContext.runAs(event.getMerchantId(), () -> subscribeForMerchant(event.getShipmentId()));
    }

    private void subscribeForMerchant(Long shipmentId) {
        Shipment shipment = shipmentMapper.selectById(shipmentId);
        if (shipment == null) {
            log.warn("包裹不存在，跳过物流订阅: shipmentId={}", shipmentId);
            return;
        }
        if (Boolean.TRUE.equals(shipment.getTrackSubscribed())) {
            log.debug("包裹已订阅物流轨迹，幂等跳过: shipmentId={}", shipmentId);
            return;
        }
        LogisticsCompany company = logisticsCompanyQueryMapper.selectByCode(shipment.getCompanyCode());
        if (company == null || company.getProviderCode() == null || company.getProviderCode().isBlank()) {
            log.warn("物流公司缺少 provider_code，跳过物流订阅: shipmentId={} companyCode={}",
                    shipmentId, shipment.getCompanyCode());
            return;
        }

        logisticsTracker.subscribe(new TrackSubscription(company.getProviderCode(), shipment.getWaybillNo(), null));
        shipmentMapper.markTrackSubscribed(shipment.getId(), LocalDateTime.now(clock));
        log.info("物流轨迹订阅成功: shipmentId={} companyCode={} providerCode={} waybillNo={}",
                shipment.getId(), shipment.getCompanyCode(), company.getProviderCode(), shipment.getWaybillNo());
    }
}
