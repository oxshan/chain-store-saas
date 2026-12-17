package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_DELETABLE;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_RECEIVABLE;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.api.dto.OrderStatus.CANCELED;
import static com.chainstore.order.api.dto.OrderStatus.CLOSED;
import static com.chainstore.order.api.dto.OrderStatus.COMPLETED;
import static com.chainstore.order.api.dto.OrderStatus.RECEIVED;
import static com.chainstore.order.api.dto.OrderStatus.SHIPPED;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.convert.OrderQueryConvert;
import com.chainstore.order.dto.MallOrderConfirmReceiveRspDTO;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.MallOrderActionService;
import com.chainstore.platform.api.MerchantSettingApi;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** C 端订单写操作事务服务实现。 */
@Service
@RequiredArgsConstructor
public class MallOrderActionServiceImpl implements MallOrderActionService {

    private final OrderMapper orderMapper;
    private final OrderOperateLogMapper orderOperateLogMapper;
    private final MerchantSettingApi merchantSettingApi;
    private final SnowflakeIdGenerator idGenerator;
    private final Clock clock;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public MallOrderConfirmReceiveRspDTO confirmReceive(long shopOrderId, long customerId) {
        Order shop = orderMapper.selectShopOrderByIdForUpdate(shopOrderId);
        if (shop == null
                || !Objects.equals(shop.getCustomerId(), customerId)
                || !Boolean.TRUE.equals(shop.getVisible())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        if (shop.getStatus() != SHIPPED) {
            throw new BizException(ORDER_NOT_RECEIVABLE);
        }

        LocalDateTime now = LocalDateTime.now(clock);
        int afterSaleDays = merchantSettingApi.currentReadOnly().afterSaleDays();
        LocalDateTime expiredAt = now.plusDays(afterSaleDays);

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
            OrderOperateLog itemLog = OrderQueryConvert.markBuyerReceived(
                    item, idGenerator.nextId(), now, null, customerId);
            if (orderMapper.updateItemFulfillment(item, SHIPPED) != 1) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            if (orderOperateLogMapper.insertItemLog(itemLog, item.getLocationId()) != 1) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
        }

        OrderOperateLog shopLog = OrderQueryConvert.markBuyerReceived(
                shop, idGenerator.nextId(), now, expiredAt, customerId);
        if (orderMapper.updateShopFulfillment(shop, SHIPPED) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (orderOperateLogMapper.insertShopLog(shopLog, shop.getLocationId()) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }

        syncPayOrderIfAllReceived(shop.getPayOrderId(), now, customerId);
        return OrderQueryConvert.toConfirmReceiveRsp(shop);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void softDelete(long shopOrderId, long customerId) {
        Order shop = orderMapper.selectShopOrderByIdForUpdate(shopOrderId);
        if (shop == null || !Objects.equals(shop.getCustomerId(), customerId)) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        if (!Boolean.TRUE.equals(shop.getVisible())) {
            return;
        }
        OrderStatus status = shop.getStatus();
        if (status != COMPLETED && status != CANCELED && status != CLOSED) {
            throw new BizException(ORDER_NOT_DELETABLE);
        }

        LocalDateTime now = LocalDateTime.now(clock);
        shop.setVisible(false);
        shop.setUpdatedAt(now);
        shop.setUpdatedBy(customerId);
        if (orderMapper.updateShopVisible(shop) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        OrderOperateLog log = OrderQueryConvert.buildBuyerDeleteLog(shop, idGenerator.nextId(), now, customerId);
        if (orderOperateLogMapper.insertShopLog(log, shop.getLocationId()) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }

    private void syncPayOrderIfAllReceived(long payOrderId, LocalDateTime now, long customerId) {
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
        OrderOperateLog payLog = OrderQueryConvert.markBuyerReceived(
                pay, idGenerator.nextId(), now, maxExpiredAt, customerId);
        if (orderMapper.updatePayFulfillment(pay, expectedPayStatus) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (orderOperateLogMapper.insertPayLog(payLog) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }
}
