package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.member.api.PointsBizType;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.api.event.OrderPaidEvent;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderPaidPointsService;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrderPaidPointsServiceImpl implements OrderPaidPointsService {

    private static final Set<OrderStatus> PAID_STATES = Set.of(
            OrderStatus.PAID, OrderStatus.SHIPPED, OrderStatus.RECEIVED, OrderStatus.COMPLETED);

    private final OrderMapper orders;
    private final AfterSaleMapper sales;
    private final MemberApi members;
    private final PointsApi points;

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public int handleOrderPaid(OrderPaidEvent event) {
        if (event == null || event.getMerchantId() == null || event.getMerchantId() <= 0
                || event.getPayOrderId() == null || event.getPayOrderId() <= 0
                || event.getPayOrderNo() == null || event.getPayOrderNo().isBlank()
                || MerchantContext.get() != null && !MerchantContext.get().equals(event.getMerchantId())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        return MerchantContext.callAs(event.getMerchantId(), () -> post(event));
    }

    private int post(OrderPaidEvent event) {
        var shops = lockShops(event);
        Order pay = lockPayment(event);
        var original = points.findOriginalEarnedPoints(pay.getMemberId(), pay.getOrderNo());
        if (original.isPresent()) {
            return original.getAsInt();
        }
        checkFirstAward(pay, shops);
        var posted = points.earn(pay.getMemberId(), pay.getPayAmount(), pay.getOrderNo());
        require(posted != null && posted.getMemberId() == pay.getMemberId()
                && posted.getBizType() == PointsBizType.EARN && posted.getChangePoints() >= 0);
        return posted.getChangePoints();
    }

    private List<Order> lockShops(OrderPaidEvent event) {
        // 与售后保持 SHOP → PAY → 售后记录的锁顺序。普通读仅定位，按 ID 升序锁定后再判断。
        var shops = new ArrayList<Order>();
        for (Order candidate : orders.selectShopOrdersByPayId(event.getPayOrderId())) {
            Order shop = orders.selectShopOrderByIdForUpdate(candidate.getId());
            require(shop != null && event.getMerchantId().equals(shop.getMerchantId())
                    && event.getPayOrderId().equals(shop.getParentOrderId())
                    && event.getPayOrderId().equals(shop.getPayOrderId()));
            shops.add(shop);
        }
        return shops;
    }

    private Order lockPayment(OrderPaidEvent event) {
        Order pay = orders.selectPayOrderByIdForUpdate(event.getPayOrderId());
        if (pay == null || pay.getLevel() != OrderLevel.PAY || !event.getMerchantId().equals(pay.getMerchantId())
                || !event.getPayOrderId().equals(pay.getId()) || !event.getPayOrderNo().equals(pay.getOrderNo())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        // outbox 的时间序列化到秒，数据库保留毫秒。
        require(pay.getPayTime() != null && event.getPaidAt() != null
                && pay.getPayTime().withNano(0).equals(event.getPaidAt().withNano(0))
                && pay.getPayAmount() != null && pay.getPayAmount() >= 0
                && pay.getCustomerId() != null && pay.getCustomerId() > 0
                && pay.getMemberId() != null && pay.getMemberId() > 0
                && pay.getStatus() != null
                && (PAID_STATES.contains(pay.getStatus()) || pay.getStatus() == OrderStatus.CLOSED));
        require(members.findMemberId(pay.getCustomerId()).filter(pay.getMemberId()::equals).isPresent());
        return pay;
    }

    private void checkFirstAward(Order pay, List<Order> shops) {
        require(pay.getStatus() != OrderStatus.CLOSED && !shops.isEmpty());
        long remaining = pay.getPayAmount();
        for (Order shop : shops) {
            require(pay.getCustomerId().equals(shop.getCustomerId()) && pay.getMemberId().equals(shop.getMemberId())
                    && pay.getPayTime().equals(shop.getPayTime())
                    && shop.getPayAmount() != null && shop.getPayAmount() >= 0 && shop.getPayAmount() <= remaining
                    && shop.getStatus() != null && PAID_STATES.contains(shop.getStatus())
                    && "NONE".equals(shop.getReverseStatus()));
            remaining -= shop.getPayAmount();
            for (var sale : sales.selectHistoryForUpdate(shop.getId())) {
                require(sale.getStatus() == AfterSaleStatus.REJECTED || sale.getStatus() == AfterSaleStatus.CANCELLED);
            }
        }
        require(remaining == 0);
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }
}
