package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.api.dto.OrderStatus.CANCELED;
import static com.chainstore.order.api.dto.OrderStatus.CLOSED;
import static com.chainstore.order.api.dto.OrderStatus.COMPLETED;
import static com.chainstore.order.api.dto.OrderStatus.RECEIVED;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.convert.OrderTimerConvert;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.OrderAutoCompleteService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 售后期到期自动完结服务实现。 */
@Service
@RequiredArgsConstructor
public class OrderAutoCompleteServiceImpl implements OrderAutoCompleteService {

    private static final Set<String> ALLOW_COMPLETE_REVERSE_STATUS =
            Set.of("NONE", "CLOSED", "REJECTED", "COMPLETED", "PARTIAL_REFUNDED", "REFUNDED");

    private final OrderMapper orderMapper;
    private final OrderOperateLogMapper orderOperateLogMapper;
    private final SnowflakeIdGenerator idGenerator;
    private final Clock clock;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean autoCompleteIfExpired(long shopOrderId) {
        MerchantContext.require();
        Order shop = orderMapper.selectShopOrderByIdForUpdate(shopOrderId);
        LocalDateTime now = LocalDateTime.now(clock);
        if (shop == null
                || shop.getStatus() != RECEIVED
                || blocksCompletion(shop)
                || shop.getExpiredAt() == null
                || shop.getExpiredAt().isAfter(now)) {
            return false;
        }

        List<Order> items = orderMapper.selectItemsByShopIdForUpdate(shop.getId(), shop.getLocationId());
        if (items.isEmpty()) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        for (Order item : items) {
            if (blocksCompletion(item)) {
                return false;
            }
        }

        boolean completedAnyItem = false;
        for (Order item : items) {
            if (item.getStatus() == CLOSED && "REFUNDED".equals(item.getReverseStatus())) {
                continue;
            }
            if (item.getStatus() != RECEIVED) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            OrderOperateLog itemLog = OrderTimerConvert.markAutoCompleted(item, idGenerator.nextId(), now);
            if (orderMapper.updateItemComplete(item, RECEIVED) != 1) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            if (orderOperateLogMapper.insertItemLog(itemLog, item.getLocationId()) != 1) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            completedAnyItem = true;
        }
        if (!completedAnyItem) {
            return false;
        }

        OrderOperateLog shopLog = OrderTimerConvert.markAutoCompleted(shop, idGenerator.nextId(), now);
        if (orderMapper.updateShopComplete(shop, RECEIVED) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (orderOperateLogMapper.insertShopLog(shopLog, shop.getLocationId()) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }

        syncPayOrderIfAllTerminal(shop.getPayOrderId(), now);
        return true;
    }

    private static boolean blocksCompletion(Order order) {
        String reverseStatus = order.getReverseStatus();
        return reverseStatus != null && !ALLOW_COMPLETE_REVERSE_STATUS.contains(reverseStatus);
    }

    private void syncPayOrderIfAllTerminal(long payOrderId, LocalDateTime now) {
        Order pay = orderMapper.selectPayOrderByIdForUpdate(payOrderId);
        if (pay == null || pay.getStatus() == COMPLETED || pay.getStatus() == CLOSED || pay.getStatus() == CANCELED) {
            return;
        }
        List<Order> shops = orderMapper.selectShopOrdersByPayId(payOrderId);
        boolean allTerminal = !shops.isEmpty() && shops.stream()
                .allMatch(s -> s.getStatus() == COMPLETED
                        || s.getStatus() == CLOSED
                        || s.getStatus() == CANCELED);
        if (!allTerminal) {
            return;
        }
        OrderStatus expectedPayStatus = pay.getStatus();
        OrderOperateLog payLog = OrderTimerConvert.markAutoCompleted(pay, idGenerator.nextId(), now);
        if (orderMapper.updatePayComplete(pay, expectedPayStatus) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (orderOperateLogMapper.insertPayLog(payLog) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }
}
