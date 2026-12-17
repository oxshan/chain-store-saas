package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.api.dto.OrderStatus.CLOSED;
import static com.chainstore.order.api.dto.OrderStatus.COMPLETED;
import static com.chainstore.order.api.dto.OrderStatus.RECEIVED;
import static com.chainstore.order.api.dto.OrderStatus.SHIPPED;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.convert.OrderTimerConvert;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.OrderAutoConfirmService;
import com.chainstore.platform.api.MerchantSettingApi;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 发货后自动确认收货与签收缩短倒计时服务实现。 */
@Service
@RequiredArgsConstructor
public class OrderAutoConfirmServiceImpl implements OrderAutoConfirmService {

    private final OrderMapper orderMapper;
    private final OrderOperateLogMapper orderOperateLogMapper;
    private final ShipmentApi shipmentApi;
    private final MerchantSettingApi merchantSettingApi;
    private final SnowflakeIdGenerator idGenerator;
    private final Clock clock;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean autoConfirmIfExpired(long shopOrderId) {
        MerchantContext.require();
        Order shop = orderMapper.selectShopOrderByIdForUpdate(shopOrderId);
        LocalDateTime now = LocalDateTime.now(clock);
        if (shop == null
                || shop.getStatus() != SHIPPED
                || shop.getExpiredAt() == null
                || shop.getExpiredAt().isAfter(now)) {
            return false;
        }

        String receiveType = OrderTimerConvert.STATUS_EX_SIGNED_AUTO_CONFIRM.equals(shop.getStatusEx())
                ? OrderTimerConvert.RECEIVE_TYPE_EXPRESS_SIGNED
                : OrderTimerConvert.RECEIVE_TYPE_AUTO_TIMEOUT;
        int afterSaleDays = merchantSettingApi.currentReadOnly().afterSaleDays();
        LocalDateTime nextExpiredAt = now.plusDays(afterSaleDays);

        List<Order> items = orderMapper.selectItemsByShopIdForUpdate(shop.getId(), shop.getLocationId());
        if (items.stream().noneMatch(item -> item.getStatus() == SHIPPED)) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        for (Order item : items) {
            if (item.getStatus() == CLOSED && "REFUNDED".equals(item.getReverseStatus())) {
                continue;
            }
            if (item.getStatus() != SHIPPED) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            OrderOperateLog itemLog = OrderTimerConvert.markAutoReceived(
                    item, idGenerator.nextId(), now, null, receiveType);
            if (orderMapper.updateItemFulfillment(item, SHIPPED) != 1) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            if (orderOperateLogMapper.insertItemLog(itemLog, item.getLocationId()) != 1) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
        }

        OrderOperateLog shopLog = OrderTimerConvert.markAutoReceived(
                shop, idGenerator.nextId(), now, nextExpiredAt, receiveType);
        if (orderMapper.updateShopFulfillment(shop, SHIPPED) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (orderOperateLogMapper.insertShopLog(shopLog, shop.getLocationId()) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }

        syncPayOrderIfAllReceived(shop.getPayOrderId(), now, receiveType);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean shortenConfirmDeadlineOnAllSigned(long shopOrderId) {
        MerchantContext.require();
        Order shop = orderMapper.selectShopOrderByIdForUpdate(shopOrderId);
        if (shop == null
                || !OrderFulfillmentType.EXPRESS.name().equals(shop.getFulfillmentType())
                || shop.getStatus() != SHIPPED) {
            return false;
        }

        List<ShipmentDTO> shipments = shipmentApi.listByShopOrderId(shopOrderId);
        List<ShipmentDTO> deliveryShipments = shipments == null
                ? List.of()
                : shipments.stream()
                        .filter(s -> s.getShipmentType() == ShipmentType.DELIVERY)
                        .toList();
        if (deliveryShipments.isEmpty()
                || deliveryShipments.stream().anyMatch(s -> s.getSignedAt() == null)) {
            return false;
        }

        LocalDateTime maxSignedAt = deliveryShipments.stream()
                .map(ShipmentDTO::getSignedAt)
                .max(LocalDateTime::compareTo)
                .orElseThrow();
        int signedAutoConfirmDays = merchantSettingApi.currentReadOnly().signedAutoConfirmDays();
        LocalDateTime candidate = maxSignedAt.plusDays(signedAutoConfirmDays);
        LocalDateTime previousExpiredAt = shop.getExpiredAt();
        if (previousExpiredAt != null && !candidate.isBefore(previousExpiredAt)) {
            return false;
        }

        LocalDateTime now = LocalDateTime.now(clock);
        OrderOperateLog shopLog = OrderTimerConvert.markSignedAutoConfirm(
                shop, idGenerator.nextId(), now, previousExpiredAt, candidate);
        if (orderMapper.updateShopFulfillment(shop, SHIPPED) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (orderOperateLogMapper.insertShopLog(shopLog, shop.getLocationId()) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        return true;
    }

    private void syncPayOrderIfAllReceived(long payOrderId, LocalDateTime now, String receiveType) {
        Order pay = orderMapper.selectPayOrderByIdForUpdate(payOrderId);
        if (pay == null || pay.getStatus() == RECEIVED || pay.getStatus() == COMPLETED) {
            return;
        }
        List<Order> shops = orderMapper.selectShopOrdersByPayId(payOrderId);
        boolean allReceived = !shops.isEmpty() && shops.stream()
                .allMatch(s -> s.getStatus() == RECEIVED || s.getStatus() == COMPLETED);
        if (!allReceived) {
            return;
        }
        LocalDateTime maxExpiredAt = shops.stream()
                .map(Order::getExpiredAt)
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElse(null);
        OrderStatus expectedPayStatus = pay.getStatus();
        OrderOperateLog payLog = OrderTimerConvert.markAutoReceived(
                pay, idGenerator.nextId(), now, maxExpiredAt, receiveType);
        if (orderMapper.updatePayFulfillment(pay, expectedPayStatus) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (orderOperateLogMapper.insertPayLog(payLog) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }
}
