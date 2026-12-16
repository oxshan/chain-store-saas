package com.chainstore.fulfillment.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.FulfillmentErrorCode;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.dto.CreateDeliveryShipmentCmd;
import com.chainstore.fulfillment.api.dto.CreateReturnShipmentCmd;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemCmd;
import com.chainstore.fulfillment.api.event.ShipmentCreatedEvent;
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
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 包裹与分包发货核心 API 实现。 */
@Service
@RequiredArgsConstructor
public class ShipmentApiImpl implements ShipmentApi {

    private final ShipmentMapper shipmentMapper;
    private final ShipmentItemMapper shipmentItemMapper;
    private final LogisticsCompanyQueryMapper logisticsCompanyQueryMapper;
    private final Clock clock;
    private final MqOutbox mqOutbox;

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
        Map<Long, Integer> items = mergeItems(cmd.getItems());
        LogisticsCompany company = enabledCompany(cmd.getCompanyCode().trim());
        Integer maxSeq = shipmentMapper.selectMaxPackageSeq(cmd.getShopOrderId(), ShipmentType.DELIVERY.name());
        return save(cmd.getShopOrderId(), null, company, cmd.getWaybillNo().trim(), cmd.getShippedBy(), maxSeq, items);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ShipmentDTO createReturnShipment(CreateReturnShipmentCmd cmd) {
        if (cmd == null || cmd.getShopOrderId() == null || cmd.getShopOrderId() <= 0
                || cmd.getAfterSaleId() == null || cmd.getAfterSaleId() <= 0
                || cmd.getWaybillNo() == null || cmd.getWaybillNo().isBlank() || cmd.getWaybillNo().trim().length() > 64
                || (cmd.getShippedBy() != null && cmd.getShippedBy() <= 0)) {
            throw new BizException(FulfillmentErrorCode.RETURN_SHIPMENT_INVALID);
        }
        if (cmd.getCompanyCode() == null || cmd.getCompanyCode().isBlank() || cmd.getCompanyCode().trim().length() > 32) {
            throw new BizException(FulfillmentErrorCode.LOGISTICS_COMPANY_INVALID);
        }
        String code = cmd.getCompanyCode().trim();
        String waybill = cmd.getWaybillNo().trim();
        Map<Long, Integer> items = mergeItems(cmd.getItems());
        Shipment existing = shipmentMapper.selectReturn(cmd.getAfterSaleId(), true);
        if (existing != null) {
            if (!cmd.getShopOrderId().equals(existing.getShopOrderId())) {
                throw new BizException(FulfillmentErrorCode.SHIPMENT_NOT_FOUND);
            }
            List<ShipmentItem> saved = shipmentItemMapper.selectByShipmentIdForUpdate(existing.getId());
            if (!code.equalsIgnoreCase(existing.getCompanyCode()) || !waybill.equals(existing.getWaybillNo())
                    || !Objects.equals(cmd.getShippedBy(), existing.getShippedBy())
                    || !items.equals(saved.stream().collect(Collectors.toMap(
                            ShipmentItem::getItemOrderId, ShipmentItem::getQuantity)))) {
                throw new BizException(FulfillmentErrorCode.RETURN_SHIPMENT_CONFLICT);
            }
            return toReturnDto(existing, saved);
        }
        LogisticsCompany company = enabledCompany(code);
        if (shipmentMapper.selectWaybillIdForUpdate(company.getCode(), waybill) != null) {
            throw new BizException(FulfillmentErrorCode.RETURN_SHIPMENT_CONFLICT);
        }
        Integer maxSeq = shipmentMapper.selectLastReturnSeqForUpdate(cmd.getShopOrderId());
        ShipmentDTO shipment;
        try {
            shipment = save(cmd.getShopOrderId(), cmd.getAfterSaleId(), company, waybill, cmd.getShippedBy(), maxSeq, items);
        } catch (DuplicateKeyException ex) {
            throw new BizException(FulfillmentErrorCode.RETURN_SHIPMENT_CONFLICT);
        }
        mqOutbox.publish(ShipmentCreatedEvent.TOPIC, null, ShipmentCreatedEvent.TOPIC + ":" + shipment.getId(),
                ShipmentCreatedEvent.builder()
                        .merchantId(MerchantContext.require()).shipmentId(shipment.getId())
                        .shopOrderId(shipment.getShopOrderId()).shipmentType(ShipmentType.RETURN)
                        .companyCode(shipment.getCompanyCode()).waybillNo(waybill).build());
        return shipment;
    }

    @Override
    public Optional<ShipmentDTO> findReturnShipment(long shopOrderId, long afterSaleId) {
        Shipment shipment = shipmentMapper.selectReturn(afterSaleId, false);
        if (shipment == null || shipment.getShopOrderId() != shopOrderId) {
            return Optional.empty();
        }
        return Optional.of(toReturnDto(shipment, shipmentItemMapper.selectByShipmentIds(List.of(shipment.getId()))));
    }

    private ShipmentDTO toReturnDto(Shipment shipment, List<ShipmentItem> items) {
        LogisticsCompany company = logisticsCompanyQueryMapper.selectByCode(shipment.getCompanyCode());
        return ShipmentConvert.toDto(shipment, company == null ? null : company.getName(), items);
    }

    private Map<Long, Integer> mergeItems(List<ShipmentItemCmd> items) {
        if (items == null || items.isEmpty()) {
            throw new BizException(FulfillmentErrorCode.SHIPMENT_ITEMS_EMPTY);
        }

        Map<Long, Integer> mergedItems = new LinkedHashMap<>();
        for (ShipmentItemCmd item : items) {
            if (item == null
                    || item.getItemOrderId() == null
                    || item.getItemOrderId() <= 0
                    || item.getQuantity() == null
                    || item.getQuantity() <= 0) {
                throw new BizException(FulfillmentErrorCode.SHIPMENT_QUANTITY_INVALID);
            }
            try {
                mergedItems.merge(item.getItemOrderId(), item.getQuantity(), Math::addExact);
            } catch (ArithmeticException ex) {
                throw new BizException(FulfillmentErrorCode.SHIPMENT_QUANTITY_INVALID);
            }
        }
        return mergedItems;
    }

    private LogisticsCompany enabledCompany(String code) {
        LogisticsCompany company = logisticsCompanyQueryMapper.selectEnabledByCode(code);
        if (company == null) {
            throw new BizException(FulfillmentErrorCode.LOGISTICS_COMPANY_INVALID);
        }

        return company;
    }

    private ShipmentDTO save(Long shopOrderId, Long afterSaleId, LogisticsCompany company, String waybill,
            Long shippedBy, Integer maxSeq, Map<Long, Integer> mergedItems) {
        int nextSeq = (maxSeq == null ? 0 : maxSeq) + 1;

        Shipment shipment = new Shipment();
        shipment.setShopOrderId(shopOrderId);
        shipment.setShipmentType((afterSaleId == null ? ShipmentType.DELIVERY : ShipmentType.RETURN).name());
        shipment.setAfterSaleId(afterSaleId);
        shipment.setPackageSeq(nextSeq);
        shipment.setCompanyCode(company.getCode());
        shipment.setWaybillNo(waybill);
        shipment.setShippedBy(shippedBy);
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
