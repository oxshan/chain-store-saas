package com.chainstore.fulfillment.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.fulfillment.api.FulfillmentErrorCode;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.dto.CreateDeliveryShipmentCmd;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemCmd;
import com.chainstore.fulfillment.bo.ItemShippedQtyBO;
import com.chainstore.fulfillment.convert.ShipmentConvert;
import com.chainstore.fulfillment.internal.logistics.LogisticsCompany;
import com.chainstore.fulfillment.mapper.LogisticsCompanyQueryMapper;
import com.chainstore.fulfillment.mapper.ShipmentItemMapper;
import com.chainstore.fulfillment.mapper.ShipmentMapper;
import com.chainstore.fulfillment.model.Shipment;
import com.chainstore.fulfillment.model.ShipmentItem;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 包裹与分包发货核心 API 实现。 */
@Service
public class ShipmentApiImpl implements ShipmentApi {

    private final ShipmentMapper shipmentMapper;
    private final ShipmentItemMapper shipmentItemMapper;
    private final LogisticsCompanyQueryMapper logisticsCompanyQueryMapper;
    private final Clock clock;

    public ShipmentApiImpl(
            ShipmentMapper shipmentMapper,
            ShipmentItemMapper shipmentItemMapper,
            LogisticsCompanyQueryMapper logisticsCompanyQueryMapper,
            Clock clock) {
        this.shipmentMapper = shipmentMapper;
        this.shipmentItemMapper = shipmentItemMapper;
        this.logisticsCompanyQueryMapper = logisticsCompanyQueryMapper;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ShipmentDTO createDeliveryShipment(CreateDeliveryShipmentCmd cmd) {
        if (cmd == null || cmd.getShopOrderId() == null || cmd.getShopOrderId() <= 0) {
            throw new IllegalArgumentException("shopOrderId 必须大于 0");
        }
        if (cmd.getWaybillNo() == null || cmd.getWaybillNo().isBlank()) {
            throw new IllegalArgumentException("运单号不能为空");
        }
        if (cmd.getCompanyCode() == null || cmd.getCompanyCode().isBlank()) {
            throw new BizException(FulfillmentErrorCode.LOGISTICS_COMPANY_INVALID);
        }
        if (cmd.getItems() == null || cmd.getItems().isEmpty()) {
            throw new BizException(FulfillmentErrorCode.SHIPMENT_ITEMS_EMPTY);
        }

        Map<Long, Integer> mergedItems = new LinkedHashMap<>();
        for (ShipmentItemCmd item : cmd.getItems()) {
            if (item == null
                    || item.getItemOrderId() == null
                    || item.getItemOrderId() <= 0
                    || item.getQuantity() == null
                    || item.getQuantity() <= 0) {
                throw new BizException(FulfillmentErrorCode.SHIPMENT_QUANTITY_INVALID);
            }
            mergedItems.merge(item.getItemOrderId(), item.getQuantity(), Integer::sum);
        }

        LogisticsCompany company = logisticsCompanyQueryMapper.selectEnabledByCode(cmd.getCompanyCode().trim());
        if (company == null) {
            throw new BizException(FulfillmentErrorCode.LOGISTICS_COMPANY_INVALID);
        }

        Integer maxSeq = shipmentMapper.selectMaxPackageSeq(cmd.getShopOrderId(), ShipmentType.DELIVERY.name());
        int nextSeq = (maxSeq == null ? 0 : maxSeq) + 1;

        Shipment shipment = new Shipment();
        shipment.setShopOrderId(cmd.getShopOrderId());
        shipment.setShipmentType(ShipmentType.DELIVERY.name());
        shipment.setAfterSaleId(null);
        shipment.setPackageSeq(nextSeq);
        shipment.setCompanyCode(company.getCode());
        shipment.setWaybillNo(cmd.getWaybillNo().trim());
        shipment.setShippedBy(cmd.getShippedBy());
        shipment.setShippedAt(LocalDateTime.now(clock));
        shipment.setTrackSubscribed(false);
        shipmentMapper.insert(shipment);

        List<ShipmentItem> savedItems = new ArrayList<>(mergedItems.size());
        for (Map.Entry<Long, Integer> entry : mergedItems.entrySet()) {
            ShipmentItem entity = new ShipmentItem();
            entity.setShipmentId(shipment.getId());
            entity.setItemOrderId(entry.getKey());
            entity.setQuantity(entry.getValue());
            shipmentItemMapper.insert(entity);
            savedItems.add(entity);
        }

        return ShipmentConvert.toDto(shipment, company.getName(), savedItems);
    }

    @Override
    public List<ShipmentDTO> listByShopOrderId(long shopOrderId) {
        List<Shipment> shipments = shipmentMapper.selectByShopOrderId(shopOrderId);
        if (shipments.isEmpty()) {
            return List.of();
        }

        List<Long> shipmentIds = shipments.stream().map(Shipment::getId).toList();
        Map<Long, List<ShipmentItem>> itemsByShipmentId = shipmentItemMapper.selectByShipmentIds(shipmentIds)
                .stream()
                .collect(Collectors.groupingBy(ShipmentItem::getShipmentId));

        Set<String> companyCodes = shipments.stream()
                .map(Shipment::getCompanyCode)
                .collect(Collectors.toSet());
        Map<String, String> companyNames = logisticsCompanyQueryMapper.selectByCodes(companyCodes)
                .stream()
                .collect(Collectors.toMap(LogisticsCompany::getCode, LogisticsCompany::getName, (a, b) -> a));

        return shipments.stream()
                .map(s -> ShipmentConvert.toDto(
                        s,
                        companyNames.get(s.getCompanyCode()),
                        itemsByShipmentId.getOrDefault(s.getId(), List.of())))
                .toList();
    }

    @Override
    public Map<Long, Integer> sumShippedQtyByShopOrderId(long shopOrderId) {
        List<ItemShippedQtyBO> rows = shipmentItemMapper.sumShippedQtyByShopOrderId(
                shopOrderId, ShipmentType.DELIVERY.name());
        Map<Long, Integer> result = new LinkedHashMap<>(rows.size());
        for (ItemShippedQtyBO row : rows) {
            result.put(row.getItemOrderId(), row.getQuantity() == null ? 0 : row.getQuantity());
        }
        return result;
    }
}
