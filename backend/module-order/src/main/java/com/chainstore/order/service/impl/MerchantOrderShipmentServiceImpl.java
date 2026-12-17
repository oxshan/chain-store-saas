package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_EXPRESS;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_SHIPPABLE;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.api.OrderErrorCode.SHIPMENT_ITEM_INVALID;
import static com.chainstore.order.api.OrderErrorCode.SHIPMENT_QUANTITY_EXCEEDED;
import static com.chainstore.order.api.dto.OrderStatus.CLOSED;
import static com.chainstore.order.api.dto.OrderStatus.COMPLETED;
import static com.chainstore.order.api.dto.OrderStatus.PAID;
import static com.chainstore.order.api.dto.OrderStatus.RECEIVED;
import static com.chainstore.order.api.dto.OrderStatus.SHIPPED;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.notification.NotificationPublisher;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.sms.SmsTemplate;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.dto.CreateDeliveryShipmentCmd;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemCmd;
import com.chainstore.fulfillment.api.event.ShipmentCreatedEvent;
import com.chainstore.order.bo.FulfillmentQuantitiesBO;
import com.chainstore.order.convert.OrderShipmentConvert;
import com.chainstore.order.convert.OrderTimerConvert;
import com.chainstore.order.dto.OrderShipmentCreateReqDTO;
import com.chainstore.order.dto.OrderShipmentItemReqDTO;
import com.chainstore.order.dto.OrderShipmentRspDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.mapper.OrderAddressMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderAddress;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.ExpressRefundService;
import com.chainstore.order.service.MerchantOrderShipmentService;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.platform.api.MerchantSettingApi;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 商户后台分包/分次发货服务实现。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MerchantOrderShipmentServiceImpl implements MerchantOrderShipmentService, ExpressRefundService {

    private static final String REFUND_REMARK = "仅退款成功后复核快递履约";

    private final OrderMapper orderMapper;
    private final OrderAddressMapper orderAddressMapper;
    private final OrderOperateLogMapper orderOperateLogMapper;
    private final ShipmentApi shipmentApi;
    private final MerchantSettingApi merchantSettingApi;
    private final CustomerApi customerApi;
    private final MqOutbox mqOutbox;
    private final NotificationPublisher notificationPublisher;
    private final SnowflakeIdGenerator idGenerator;
    private final Clock clock;
    private final OrderAfterSaleService afterSales;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public OrderShipmentRspDTO createShipment(long shopOrderId, OrderShipmentCreateReqDTO request) {
        StaffAccess staff = StaffContext.require();
        long merchantId = MerchantContext.require();

        Order shop = orderMapper.selectShopOrderByIdForUpdate(shopOrderId);
        if (shop == null) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        StaffContext.requireLocation(shop.getLocationId());

        if (!OrderFulfillmentType.EXPRESS.name().equals(shop.getFulfillmentType())) {
            throw new BizException(ORDER_NOT_EXPRESS);
        }
        if (shop.getStatus() != PAID) {
            throw new BizException(ORDER_NOT_SHIPPABLE);
        }

        List<Order> itemOrders = orderMapper.selectItemsByShopIdForUpdate(shop.getId(), shop.getLocationId());
        if (itemOrders.isEmpty()) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        Map<Long, Order> itemsById = itemOrders.stream()
                .collect(Collectors.toMap(Order::getId, Function.identity(), (a, b) -> a));

        Map<Long, Integer> requestedByItemId = new LinkedHashMap<>();
        for (OrderShipmentItemReqDTO itemReq : request.getItems()) {
            if (!itemsById.containsKey(itemReq.getItemOrderId())) {
                throw new BizException(SHIPMENT_ITEM_INVALID);
            }
            requestedByItemId.merge(itemReq.getItemOrderId(), itemReq.getQuantity(), Math::addExact);
        }

        Map<Long, Integer> alreadyShipped = shipmentApi.sumShippedQtyByShopOrderId(shop.getId());
        var quantities = afterSales.lockFulfillmentQuantities(shop, itemOrders, alreadyShipped);
        for (Map.Entry<Long, Integer> entry : requestedByItemId.entrySet()) {
            Order itemOrder = itemsById.get(entry.getKey());
            int shippedBefore = alreadyShipped.getOrDefault(entry.getKey(), 0);
            int remaining = itemOrder.getQuantity() - shippedBefore - quantities.getReserved().getOrDefault(entry.getKey(), 0);
            if (entry.getValue() > remaining) {
                throw new BizException(SHIPMENT_QUANTITY_EXCEEDED);
            }
            if (itemOrder.getStatus() != PAID) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
        }

        List<ShipmentItemCmd> itemCmds = requestedByItemId.entrySet().stream()
                .map(e -> ShipmentItemCmd.builder().itemOrderId(e.getKey()).quantity(e.getValue()).build())
                .toList();
        ShipmentDTO shipment = shipmentApi.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                .shopOrderId(shop.getId())
                .companyCode(request.getCompanyCode().trim())
                .waybillNo(request.getWaybillNo().trim())
                .shippedBy(staff.staffId())
                .items(itemCmds)
                .build());

        LocalDateTime now = shipment.getShippedAt() != null ? shipment.getShippedAt() : LocalDateTime.now(clock);
        String remark = shipment.getCompanyCode() + ":" + shipment.getWaybillNo() + "#pkg" + shipment.getPackageSeq();

        Map<Long, Integer> shipped = new HashMap<>(alreadyShipped);
        requestedByItemId.forEach((id, added) -> shipped.merge(id, added, Math::addExact));
        boolean allShipped = reconcile(shop, itemOrders, quantities, shipped, requestedByItemId,
                now, staff.staffId(), remark);

        ShipmentCreatedEvent event = ShipmentCreatedEvent.builder()
                .merchantId(merchantId)
                .shipmentId(shipment.getId())
                .shopOrderId(shop.getId())
                .shipmentType(ShipmentType.DELIVERY)
                .companyCode(shipment.getCompanyCode())
                .waybillNo(shipment.getWaybillNo())
                .build();
        mqOutbox.publish(
                ShipmentCreatedEvent.TOPIC,
                null,
                ShipmentCreatedEvent.TOPIC + ":" + shipment.getId(),
                event);

        publishShippedSms(shop, shipment);

        return OrderShipmentConvert.toRsp(shipment, shop, allShipped);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void reconcileAfterRefund(long shopId, long locationId, long customerId) {
        MerchantContext.require();
        Order shop = orderMapper.selectShopOrderByIdForUpdate(shopId);
        if (shop == null || !Objects.equals(shop.getLocationId(), locationId)
                || !Objects.equals(shop.getCustomerId(), customerId)) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        if (!OrderFulfillmentType.EXPRESS.name().equals(shop.getFulfillmentType())) {
            throw new BizException(ORDER_NOT_EXPRESS);
        }
        if (shop.getStatus() != PAID) {
            return;
        }
        List<Order> items = orderMapper.selectItemsByShopIdForUpdate(shopId, locationId);
        Map<Long, Integer> shipped = shipmentApi.sumShippedQtyByShopOrderId(shopId);
        var quantities = afterSales.lockFulfillmentQuantities(shop, items, shipped);
        if (shipped.values().stream().noneMatch(quantity -> quantity > 0) || quantities.getRefundedOnly().isEmpty()) {
            return;
        }
        reconcile(shop, items, quantities, shipped, Map.of(), LocalDateTime.now(clock), null, REFUND_REMARK);
    }

    private List<ShipmentDTO> deliveryHistory(long shopId) {
        List<ShipmentDTO> deliveries = shipmentApi.listByShopOrderId(shopId).stream()
                .filter(delivery -> delivery.getShipmentType() == ShipmentType.DELIVERY).toList();
        if (deliveries.isEmpty() || deliveries.stream().anyMatch(delivery -> delivery.getShippedAt() == null)) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        return deliveries;
    }

    private boolean reconcile(Order shop, List<Order> items, FulfillmentQuantitiesBO quantities,
                              Map<Long, Integer> shipped, Map<Long, Integer> added,
                              LocalDateTime now, Long staffId, String remark) {
        List<ShipmentDTO> deliveries = added.isEmpty() ? deliveryHistory(shop.getId()) : List.of();
        boolean complete = items.stream().allMatch(item -> shipped.getOrDefault(item.getId(), 0)
                == quantities.required(item.getId(), item.getQuantity()));
        for (Order item : items) {
            long id = item.getId();
            int required = quantities.required(id, item.getQuantity());
            int delivered = shipped.getOrDefault(id, 0);
            if ((item.getStatus() == CLOSED && "REFUNDED".equals(item.getReverseStatus()))
                    || (item.getStatus() == SHIPPED && delivered == required && delivered > 0)) {
                continue;
            }
            if (item.getStatus() != PAID) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            OrderOperateLog itemLog;
            if (required == 0 && complete) {
                if (item.getShipTime() != null || !"REFUNDED".equals(item.getReverseStatus())) {
                    throw new BizException(ORDER_STATUS_CONFLICT);
                }
                itemLog = OrderShipmentConvert.closeRefundedItem(item, idGenerator.nextId(), now);
            } else if (delivered > 0 && delivered == required && !added.containsKey(id)) {
                if (deliveries.isEmpty()) {
                    deliveries = deliveryHistory(shop.getId());
                }
                itemLog = OrderShipmentConvert.markShipped(
                        item, idGenerator.nextId(), now, lastShipment(deliveries, id), null, null, REFUND_REMARK);
            } else if (added.containsKey(id)) {
                itemLog = delivered == required
                        ? OrderShipmentConvert.markShipped(item, idGenerator.nextId(), now, now, null, staffId, remark)
                        : OrderShipmentConvert.markPartialShipped(item, idGenerator.nextId(), now, staffId, remark);
            } else {
                continue;
            }
            if (orderMapper.updateItemFulfillment(item, PAID) != 1
                    || orderOperateLogMapper.insertItemLog(itemLog, item.getLocationId()) != 1) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
        }
        if (!complete && added.isEmpty()) {
            return false;
        }
        OrderOperateLog shopLog;
        OrderOperateLog signedLog = null;
        LocalDateTime lastShipped = added.isEmpty() ? lastShipment(deliveries, null) : now;
        if (complete) {
            var settings = merchantSettingApi.currentReadOnly();
            LocalDateTime deadline = lastShipped.plusDays(settings.autoConfirmDays());
            shopLog = OrderShipmentConvert.markShipped(
                    shop, idGenerator.nextId(), now, lastShipped, deadline, staffId, remark);
            if (added.isEmpty() && deliveries.stream().allMatch(delivery -> delivery.getSignedAt() != null)) {
                LocalDateTime signedDeadline = deliveries.stream().map(ShipmentDTO::getSignedAt)
                        .max(LocalDateTime::compareTo).orElseThrow().plusDays(settings.signedAutoConfirmDays());
                if (signedDeadline.isBefore(deadline)) {
                    signedLog = OrderTimerConvert.markSignedAutoConfirm(
                            shop, idGenerator.nextId(), now, deadline, signedDeadline);
                }
            }
        } else {
            shopLog = OrderShipmentConvert.markPartialShipped(shop, idGenerator.nextId(), now, staffId, remark);
        }
        if (orderMapper.updateShopFulfillment(shop, PAID) != 1
                || orderOperateLogMapper.insertShopLog(shopLog, shop.getLocationId()) != 1
                || (signedLog != null && orderOperateLogMapper.insertShopLog(signedLog, shop.getLocationId()) != 1)) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (complete) {
            syncPayOrderIfAllShipped(shop.getPayOrderId(), now, lastShipped, staffId, remark);
        }
        return complete;
    }

    private static LocalDateTime lastShipment(List<ShipmentDTO> deliveries, Long itemId) {
        return deliveries.stream().filter(delivery -> itemId == null || delivery.getItems().stream()
                        .anyMatch(line -> itemId.equals(line.getItemOrderId())))
                .map(ShipmentDTO::getShippedAt).max(LocalDateTime::compareTo)
                .orElseThrow(() -> new BizException(ORDER_STATUS_CONFLICT));
    }

    private void syncPayOrderIfAllShipped(long payOrderId, LocalDateTime now, LocalDateTime shippedAt,
                                          Long staffId, String remark) {
        Order pay = orderMapper.selectPayOrderByIdForUpdate(payOrderId);
        if (pay == null || pay.getStatus() != PAID) {
            return;
        }
        List<Order> shops = orderMapper.selectShopOrdersByPayId(payOrderId);
        boolean allDispatched = !shops.isEmpty() && shops.stream()
                .allMatch(s -> s.getStatus() == SHIPPED || s.getStatus() == RECEIVED || s.getStatus() == COMPLETED);
        if (!allDispatched) {
            return;
        }
        LocalDateTime maxExpiredAt = shops.stream()
                .map(Order::getExpiredAt)
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElse(null);
        OrderOperateLog payLog = OrderShipmentConvert.markShipped(
                pay, idGenerator.nextId(), now, shippedAt, maxExpiredAt, staffId, remark);
        if (orderMapper.updatePayFulfillment(pay, PAID) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (orderOperateLogMapper.insertPayLog(payLog) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }

    private void publishShippedSms(Order shop, ShipmentDTO shipment) {
        Optional<String> receiverPhone = resolveShippingPhone(shop);
        if (receiverPhone.isEmpty()) {
            log.warn("订单缺少收货人及顾客通知手机号，跳过发货短信登记: shopOrderId={}", shop.getId());
            return;
        }
        String companyName = shipment.getCompanyName() != null ? shipment.getCompanyName() : shipment.getCompanyCode();
        notificationPublisher.publish(
                "express-shipped:" + shipment.getId(),
                receiverPhone.get(),
                SmsTemplate.EXPRESS_SHIPPED,
                Map.of(
                        "companyName", companyName,
                        "waybillNo", shipment.getWaybillNo()));
    }

    private Optional<String> resolveShippingPhone(Order shop) {
        List<OrderAddress> addresses = orderAddressMapper.selectShopAddresses(shop.getId(), shop.getLocationId());
        Optional<String> shipToPhone = addresses.stream()
                .filter(addr -> "SHIP_TO".equals(addr.getAddressType()))
                .map(OrderAddress::getPhone)
                .filter(phone -> phone != null && !phone.isBlank())
                .map(String::trim)
                .findFirst();
        if (shipToPhone.isPresent()) {
            return shipToPhone;
        }
        return customerApi.findNotificationPhone(shop.getCustomerId());
    }
}
