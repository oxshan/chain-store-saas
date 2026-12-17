package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.AfterSaleProgressBO;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.bo.FulfillmentQuantitiesBO;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAfterSaleService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrderAfterSaleServiceImpl implements OrderAfterSaleService {

    private static final Set<OrderStatus> ACTIVE = Set.of(OrderStatus.PAID, OrderStatus.SHIPPED, OrderStatus.RECEIVED);

    private final OrderMapper orders;
    private final AfterSaleMapper sales;
    private final AfterSaleItemMapper lines;
    private final Clock clock;

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public Map<Long, Integer> lockFulfillmentReservations(Order lockedShop, List<Order> lockedItems,
                                                          Map<Long, Integer> shipped) {
        return lockFulfillmentQuantities(lockedShop, lockedItems, shipped).getReserved();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public FulfillmentQuantitiesBO lockFulfillmentQuantities(Order lockedShop, List<Order> lockedItems,
                                                             Map<Long, Integer> shipped) {
        MerchantContext.require();
        Order pay = orders.selectPayOrderByIdForUpdate(lockedShop.getPayOrderId());
        if (pay == null || pay.getStatus() != OrderStatus.PAID) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        try {
            var history = sales.selectHistoryForUpdate(lockedShop.getId());
            var details = lines.selectHistoryForUpdate(lockedShop.getId());
            var review = AfterSaleReconciliation.review(lockedShop, pay, lockedItems, history, details);
            return FulfillmentReservations.calculate(lockedShop, lockedItems, history, details, review, shipped);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        } catch (DataAccessException failure) {
            if (failure.getMostSpecificCause() instanceof IllegalArgumentException) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            throw failure;
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public AfterSaleReviewBO lockAndReview(long shopId, long locationId, long customerId) {
        return review(shopId, locationId, customerId, false);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public AfterSaleReviewBO synchronize(long shopId, long locationId, long customerId) {
        return review(shopId, locationId, customerId, true);
    }

    private AfterSaleReviewBO review(long shopId, long locationId, long customerId, boolean write) {
        MerchantContext.require();
        Order shop = orders.selectShopOrderByIdForUpdate(shopId);
        if (shop == null || !Long.valueOf(locationId).equals(shop.getLocationId()) || shop.getCustomerId() != customerId) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        if (!ACTIVE.contains(shop.getStatus()) || shop.getPayOrderId() == null || shop.getFreightAmount() == null) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        List<Order> items = orders.selectItemsByShopIdForUpdate(shopId, locationId);
        Order pay = orders.selectPayOrderByIdForUpdate(shop.getPayOrderId());
        if (pay == null || !ACTIVE.contains(pay.getStatus())) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        AfterSaleReviewBO result;
        try {
            result = AfterSaleReconciliation.review(shop, pay, items, sales.selectHistoryForUpdate(shopId),
                    lines.selectHistoryForUpdate(shopId));
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        } catch (DataAccessException failure) {
            if (failure.getMostSpecificCause() instanceof IllegalArgumentException) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            throw failure;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        for (Order item : items) {
            AfterSaleProgressBO row = result.getItems().get(item.getId());
            if (!ACTIVE.contains(item.getStatus()) && !(item.getStatus() == OrderStatus.CLOSED
                    && "REFUNDED".equals(item.getReverseStatus()) && row.getRefundedQuantity() == item.getQuantity())) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            if (write) {
                update(item, row, now);
            }
        }
        if (write) {
            update(shop, result.getShop(), now);
        }
        return result;
    }

    private void update(Order order, AfterSaleProgressBO progress, LocalDateTime now) {
        String status = progress.reverseStatus(order.getQuantity());
        boolean changed = !status.equals(order.getReverseStatus());
        if (order.getLevel() == OrderLevel.ITEM) {
            changed |= order.getRefundedQuantity() != progress.getRefundedQuantity()
                    || order.getRefundedAmount() != progress.getRefundedAmount();
            order.setRefundedQuantity(progress.getRefundedQuantity());
            order.setRefundedAmount(progress.getRefundedAmount());
        }
        if (changed) {
            order.setReverseStatus(status);
            int rows = order.getLevel() == OrderLevel.ITEM
                    ? orders.updateItemReverseStatus(order, now) : orders.updateShopReverseStatus(order, now);
            if (rows != 1) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
        }
    }
}
