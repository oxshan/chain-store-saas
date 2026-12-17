package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.api.dto.OrderStatus.CLOSED;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.mapper.RefundCloseMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.RefundCloseService;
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
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class RefundCloseServiceImpl implements RefundCloseService {

    private static final Set<OrderStatus> ACTIVE = Set.of(OrderStatus.PAID, OrderStatus.SHIPPED, OrderStatus.RECEIVED);

    private final OrderMapper orders;
    private final RefundCloseMapper closing;
    private final AfterSaleMapper sales;
    private final AfterSaleItemMapper lines;
    private final OrderOperateLogMapper logs;
    private final SnowflakeIdGenerator ids;
    private final Clock clock;
    private final JsonMapper json;

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void closeIfFullyRefunded(long shopId, long locationId, long customerId, long afterSaleId) {
        Long merchant = MerchantContext.require();
        Order shop = orders.selectShopOrderByIdForUpdate(shopId);
        if (shop == null || !merchant.equals(shop.getMerchantId()) || locationId <= 0
                || !Long.valueOf(locationId).equals(shop.getLocationId()) || shop.getCustomerId() != customerId) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        require(shop.getPayOrderId() != null);
        var items = closing.lockItems(shopId);
        Order pay = orders.selectPayOrderByIdForUpdate(shop.getPayOrderId());
        require(pay != null && pay.getParentOrderId() == null && pay.getPayOrderId() == null
                && pay.getReverseStatus() == null);
        var shops = orders.selectShopOrdersByPayId(pay.getId());
        require(shops.size() == 1 && shop.getId().equals(shops.getFirst().getId()));
        var review = review(shop, pay, items, afterSaleId);
        var total = review.getShop();
        boolean replay = shop.getStatus() == CLOSED;
        require(total.reverseStatus(shop.getQuantity()).equals(shop.getReverseStatus()));
        require(replay ? closedByRefund(shop) && closedByRefund(pay)
                : ACTIVE.contains(shop.getStatus()) && ACTIVE.contains(pay.getStatus()));
        for (Order item : items) {
            var row = review.getItems().get(item.getId());
            require(row.getRefundedQuantity() == item.getRefundedQuantity()
                    && row.getRefundedAmount() == item.getRefundedAmount()
                    && row.reverseStatus(item.getQuantity()).equals(item.getReverseStatus()));
            require(item.getStatus() == CLOSED ? "REFUNDED".equals(item.getReverseStatus())
                    : !replay && ACTIVE.contains(item.getStatus()));
        }
        if (total.getPendingQuantity() > 0 || total.getRefundedQuantity() < shop.getQuantity()) {
            require(!replay);
            return;
        }
        require(total.getRefundedQuantity() == shop.getQuantity() && total.getRefundedAmount() == shop.getPayAmount()
                && total.getRefundedPoints() == shop.getPointsUsed()
                && review.getRefundedFreightAmount() == shop.getFreightAmount());
        if (!replay) {
            LocalDateTime now = LocalDateTime.now(clock);
            for (Order item : items) {
                if (item.getStatus() != CLOSED) {
                    close(item, now);
                }
            }
            close(shop, now);
            close(pay, now);
        }
    }

    private AfterSaleReviewBO review(Order shop, Order pay, List<Order> items, long afterSaleId) {
        try {
            var history = sales.selectHistoryForUpdate(shop.getId());
            var target = history.stream().filter(sale -> sale.getId() == afterSaleId
                    && shop.getMerchantId().equals(sale.getMerchantId())
                    && shop.getId().equals(sale.getShopOrderId()) && shop.getLocationId().equals(sale.getLocationId()))
                    .findFirst().orElseThrow(() -> new BizException(ORDER_NOT_FOUND));
            require(target.getStatus() == AfterSaleStatus.REFUNDED);
            for (var sale : history) {
                if (sale.getStatus() == AfterSaleStatus.REFUNDED) {
                    require(sale.getRefundedAt() != null && sale.getType() != null
                            && sale.getAfterSaleNo() != null && !sale.getAfterSaleNo().isBlank());
                }
            }
            return AfterSaleReconciliation.review(shop, pay, items, history, lines.selectHistoryForUpdate(shop.getId()));
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        } catch (DataAccessException failure) {
            if (failure.getMostSpecificCause() instanceof IllegalArgumentException) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            throw failure;
        }
    }

    private static boolean closedByRefund(Order order) {
        return order.getStatus() == CLOSED && "REFUNDED".equals(order.getCancelReason())
                && order.getCancelTime() != null && order.getStatusEx() == null && order.getExpiredAt() == null;
    }

    private void close(Order order, LocalDateTime now) {
        require(closing.close(order, now) == 1);
        var log = new OrderOperateLog();
        log.setId(ids.nextId());
        log.setOrderId(order.getId());
        log.setLevel(order.getLevel());
        log.setOperateType("CLOSE");
        log.setOperatorType("SYSTEM");
        var before = json.createObjectNode().put("status", order.getStatus().name());
        if (order.getStatusEx() != null) {
            before.put("statusEx", order.getStatusEx());
        }
        log.setFromContent(json.writeValueAsString(before));
        log.setToContent(json.writeValueAsString(Map.of("status", "CLOSED", "cancelReason", "REFUNDED")));
        log.setRemark("整单退款成功");
        log.setCreatedAt(now);
        int inserted = switch (order.getLevel()) {
            case ITEM -> logs.insertItemLog(log, order.getLocationId());
            case SHOP -> logs.insertShopLog(log, order.getLocationId());
            case PAY -> logs.insertPayLog(log);
        };
        require(inserted == 1);
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }
}
