package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.INVALID_CANCEL_REQUEST;
import static com.chainstore.order.api.OrderErrorCode.ORDER_CANCEL_NOT_ALLOWED;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_EXPIRED;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.api.dto.OrderStatus.CANCELED;
import static com.chainstore.order.api.dto.OrderStatus.CREATED;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.inventory.api.dto.StockBizType;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.marketing.api.MemberCouponApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.order.api.OrderLifecycleApi;
import com.chainstore.order.convert.OrderCancelConvert;
import com.chainstore.order.convert.OrderPromotionConvert;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.store.api.PickupSlotApi;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class OrderLifecycleApiImpl implements OrderLifecycleApi {

    private final OrderMapper orders;
    private final OrderOperateLogMapper logs;
    private final StockApi stock;
    private final PickupSlotApi slots;
    private final PickupCodeApi pickupCodes;
    private final MemberCouponApi coupons;
    private final PointsApi points;
    private final SnowflakeIdGenerator ids;
    private final Clock clock;
    private final JsonMapper json;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelUnpaid(long payOrderId, String cancelReason, String operatorType, Long operatorId) {
        boolean buyer = "BUYER_CANCEL".equals(cancelReason) && "CUSTOMER".equals(operatorType)
                && operatorId != null && operatorId > 0;
        boolean timeout = "TIMEOUT".equals(cancelReason) && "SYSTEM".equals(operatorType) && operatorId == null;
        if (!buyer && !timeout) {
            throw new BizException(INVALID_CANCEL_REQUEST);
        }
        MerchantContext.require();
        Order pay = orders.selectPayOrderByIdForUpdate(payOrderId);
        if (pay == null || (buyer && !operatorId.equals(pay.getCustomerId()))) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        if (pay.getStatus() == CANCELED) {
            return;
        }
        if (pay.getStatus() != CREATED || pay.getPayTime() != null) {
            throw new BizException(ORDER_CANCEL_NOT_ALLOWED);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (timeout && (pay.getExpiredAt() == null || now.isBefore(pay.getExpiredAt()))) {
            throw new BizException(ORDER_NOT_EXPIRED);
        }

        List<Order> shops = orders.selectShopOrdersByPayId(payOrderId);
        checkChildren(pay, shops);
        Map<Long, List<StockLine>> returns = new HashMap<>();
        for (Order shop : shops) {
            List<Order> items = orders.selectItemsByShopId(shop.getId(), shop.getLocationId());
            checkChildren(shop, items);
            Map<Long, Integer> quantities = new TreeMap<>();
            for (Order item : items) {
                if (item.getSkuId() == null) {
                    throw new BizException(ORDER_STATUS_CONFLICT);
                }
                quantities.merge(item.getSkuId(), item.getQuantity(), Math::addExact);
                cancel(item, now, cancelReason, operatorType, operatorId);
            }
            returns.put(shop.getId(), quantities.entrySet().stream()
                    .map(entry -> new StockLine(entry.getKey(), entry.getValue())).toList());
        }
        for (Order shop : shops) {
            cancel(shop, now, cancelReason, operatorType, operatorId);
        }
        cancel(pay, now, cancelReason, operatorType, operatorId);
        for (Order shop : shops) {
            release(shop, returns.get(shop.getId()));
        }
    }

    private void checkChildren(Order parent, List<Order> children) {
        long quantity = 0;
        for (Order child : children) {
            if (child.getStatus() != CREATED || child.getPayTime() != null || child.getLocationId() == null
                    || child.getQuantity() <= 0 || !parent.getCustomerId().equals(child.getCustomerId())
                    || !parent.getMemberId().equals(child.getMemberId())) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            quantity += child.getQuantity();
        }
        if (children.isEmpty() || quantity != parent.getQuantity()) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }

    private void cancel(Order order, LocalDateTime now, String reason, String operatorType, Long operatorId) {
        OrderOperateLog log = OrderCancelConvert.cancel(order, ids.nextId(), now, reason, operatorType, operatorId);
        int updated = switch (order.getLevel()) {
            case ITEM -> orders.updateItemStatus(order, CREATED);
            case SHOP -> orders.updateShopStatus(order, CREATED);
            case PAY -> orders.updatePayStatus(order, CREATED);
        };
        if (updated != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        int inserted = switch (order.getLevel()) {
            case ITEM -> logs.insertItemLog(log, order.getLocationId());
            case SHOP -> logs.insertShopLog(log, order.getLocationId());
            case PAY -> logs.insertPayLog(log);
        };
        if (inserted != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }

    private void release(Order shop, List<StockLine> lines) {
        String orderNo = shop.getOrderNo();
        stock.restore(shop.getLocationId(), lines, StockBizType.ORDER_CANCEL_RETURN, orderNo);
        if ("PICKUP".equals(shop.getFulfillmentType())) {
            slots.release(orderNo);
            pickupCodes.voidByShopOrderId(shop.getId());
        }
        Long couponId = OrderPromotionConvert.memberCouponId(json, shop.getPromotionDetail());
        if (couponId != null) {
            coupons.release(couponId, shop.getId());
        }
        if (shop.getPointsUsed() > 0) {
            points.returnUsed(shop.getMemberId(), shop.getPointsUsed(), orderNo);
        }
    }
}
