package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_ALREADY_CANCELED;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_PAYABLE;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.api.dto.OrderStatus.CANCELED;
import static com.chainstore.order.api.dto.OrderStatus.CREATED;
import static com.chainstore.order.api.dto.OrderStatus.PAID;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.Realm;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.marketing.api.MemberCouponApi;
import com.chainstore.order.api.OrderPayApi;
import com.chainstore.order.api.dto.PayOrderStatusDTO;
import com.chainstore.order.api.dto.PayOrderSummaryDTO;
import com.chainstore.order.convert.OrderPayConvert;
import com.chainstore.order.convert.OrderPromotionConvert;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.OrderOutboxService;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class OrderPayApiImpl implements OrderPayApi {

    private final OrderMapper orders;
    private final OrderOperateLogMapper logs;
    private final MemberCouponApi coupons;
    private final OrderOutboxService outbox;
    private final StoreLocationApi storeLocations;
    private final SnowflakeIdGenerator ids;
    private final Clock clock;
    private final JsonMapper json;

    @Override
    public PayOrderSummaryDTO getPayOrderForPayment(long payOrderId) {
        Order pay = requireVisiblePayOrder(payOrderId);
        requireCreated(pay);
        if (pay.getPayAmount() <= 0 || pay.getExpiredAt() == null
                || !LocalDateTime.now(clock).isBefore(pay.getExpiredAt())) {
            throw new BizException(ORDER_NOT_PAYABLE);
        }
        return OrderPayConvert.summary(pay);
    }

    @Override
    public PayOrderStatusDTO getPayOrderStatus(long payOrderId) {
        Order pay = requireVisiblePayOrder(payOrderId);
        List<Order> shops = orders.selectShopOrdersByPayId(payOrderId);
        Order firstShop = shops.isEmpty() ? null : shops.getFirst();
        String pickupLocationName = null;
        if (firstShop != null && firstShop.getPickupLocationId() != null) {
            pickupLocationName = storeLocations.findByIds(List.of(firstShop.getPickupLocationId())).stream()
                    .findFirst()
                    .map(LocationInfo::getName)
                    .orElse(null);
        }
        return OrderPayConvert.status(pay, firstShop, pickupLocationName);
    }

    private Order requireVisiblePayOrder(long payOrderId) {
        MerchantContext.require();
        Order pay = orders.selectPayOrderById(payOrderId);
        LoginUser user = LoginUser.current().orElse(null);
        if (pay == null || (user != null && (user.realm() != Realm.CUSTOMER || user.userId() != pay.getCustomerId()))) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        return pay;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void markPaid(long payOrderId, LocalDateTime paidAt, String payNo) {
        MerchantContext.require();
        Order pay = orders.selectPayOrderByIdForUpdate(payOrderId);
        if (pay == null) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        if (pay.getStatus() == PAID) {
            return;
        }
        if (pay.getStatus() == CANCELED) {
            throw new BizException(ORDER_ALREADY_CANCELED);
        }
        requireCreated(pay);
        boolean validReference = pay.getPayAmount() == 0 ? payNo == null : payNo != null && !payNo.isBlank();
        if (paidAt == null || pay.getPayAmount() < 0 || !validReference) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }

        LocalDateTime now = LocalDateTime.now(clock);
        List<Order> shops = orders.selectShopOrdersByPayId(payOrderId);
        checkChildren(pay, shops);
        for (Order shop : shops) {
            List<Order> items = orders.selectItemsByShopId(shop.getId(), shop.getLocationId());
            checkChildren(shop, items);
            for (Order item : items) {
                confirm(item, now, paidAt, payNo);
            }
        }
        for (Order shop : shops) {
            confirm(shop, now, paidAt, payNo);
        }
        confirm(pay, now, paidAt, payNo);
        for (Order shop : shops) {
            Long couponId = OrderPromotionConvert.memberCouponId(json, shop.getPromotionDetail());
            if (couponId != null) {
                coupons.use(couponId, shop.getId());
            }
        }
        if (!outbox.registerPaid(payOrderId)) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }

    private void requireCreated(Order order) {
        if (order.getStatus() != CREATED || order.getPayTime() != null) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }

    private void checkChildren(Order parent, List<Order> children) {
        long quantity = parent.getQuantity();
        long amount = parent.getPayAmount();
        if (parent.getLevel() == OrderLevel.SHOP && parent.getFreightAmount() != null) {
            if (parent.getFreightAmount() < 0 || parent.getFreightAmount() > amount) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            amount -= parent.getFreightAmount();
        }
        for (Order child : children) {
            requireCreated(child);
            if (child.getLocationId() == null || !parent.getCustomerId().equals(child.getCustomerId())
                    || !parent.getMemberId().equals(child.getMemberId()) || child.getQuantity() <= 0
                    || child.getPayAmount() < 0 || child.getPayAmount() > amount) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            quantity -= child.getQuantity();
            amount -= child.getPayAmount();
        }
        if (children.isEmpty() || quantity != 0 || amount != 0) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }

    private void confirm(Order order, LocalDateTime now, LocalDateTime paidAt, String payNo) {
        OrderOperateLog log = OrderPayConvert.paid(order, ids.nextId(), now, paidAt, payNo);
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
}
