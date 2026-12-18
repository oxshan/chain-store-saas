package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDED;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.AfterSaleRefundGateway;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.enums.AfterSaleEvent;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.AfterSaleReceiptMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.AfterSaleRefundSettlementService;
import com.chainstore.order.service.ExpressRefundService;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundCloseService;
import com.chainstore.order.service.RefundCouponService;
import com.chainstore.order.service.RefundEarnedPointsService;
import com.chainstore.order.service.RefundNotificationService;
import com.chainstore.order.service.RefundPickupService;
import com.chainstore.order.service.RefundStockService;
import com.chainstore.order.service.RefundUsedPointsService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class AfterSaleRefundSettlementServiceImpl implements AfterSaleRefundSettlementService {

    private final OrderMapper orders;
    private final AfterSaleMapper sales;
    private final AfterSaleReceiptMapper receipts;
    private final OrderAfterSaleService reviews;
    private final RefundStockService stock;
    private final RefundUsedPointsService usedPoints;
    private final RefundEarnedPointsService earnedPoints;
    private final RefundCouponService coupons;
    private final RefundPickupService pickup;
    private final ExpressRefundService express;
    private final RefundNotificationService notifications;
    private final RefundCloseService closing;
    private final OrderOperateLogMapper logs;
    private final AfterSaleRefundGateway refundGateway;
    private final SnowflakeIdGenerator ids;
    private final Clock clock;
    private final JsonMapper json;

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public boolean onRefundSucceeded(long payOrderId, long afterSaleId, String refundNo, long refundAmount) {
        Long merchant = MerchantContext.require();
        Integer isolation = TransactionSynchronizationManager.getCurrentTransactionIsolationLevel();
        require(!TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                && (isolation == null || Objects.equals(isolation, Isolation.READ_COMMITTED.value())));
        if (payOrderId <= 0 || afterSaleId <= 0) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        require(StringUtils.hasText(refundNo) && refundAmount > 0);

        // 1. 普通读定位目标 SHOP，验证租户可见性与 PAY 归属。
        Order located = receipts.findShop(afterSaleId);
        if (located == null || located.getId() == null || located.getLocationId() == null
                || located.getCustomerId() == null) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        require(Long.valueOf(payOrderId).equals(located.getPayOrderId()));

        // 2. 严格遵循防死锁锁序：按 SHOP ID 升序锁定同 PAY 下全部 SHOP → 锁 PAY → 锁目标 AfterSale。
        List<Order> shops = lockShops(merchant, payOrderId, located.getId(), null, null);
        Order targetShop = findTargetShop(shops, located.getId());
        lockPositivePay(merchant, payOrderId, targetShop, shops);
        AfterSale sale = lockTargetSale(merchant, targetShop, afterSaleId);
        validateSale(targetShop, sale, refundAmount);

        // 3. 在同一事务内核验支付侧已真实入账 SUCCESS，绝不凭渠道受理或非核验状态入账。
        LocalDateTime refundedAt = refundGateway
                .findRefundedAt(refundNo, payOrderId, afterSaleId, refundAmount)
                .orElseThrow(() -> new BizException(ORDER_STATUS_CONFLICT));

        return settle(targetShop, sale, refundAmount, refundNo, refundedAt);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public boolean settleZeroCashRefund(long shopId, long locationId, long customerId, long afterSaleId) {
        Long merchant = MerchantContext.require();
        require(!TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                && Objects.equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),
                        Isolation.READ_COMMITTED.value()));
        if (shopId <= 0 || locationId <= 0 || customerId <= 0 || afterSaleId <= 0) {
            throw new BizException(ORDER_NOT_FOUND);
        }

        // 1. 普通读定位目标 SHOP，校验租户、门店与顾客归属。
        Order located = orders.selectShopOrderById(shopId, locationId);
        if (located == null || !merchant.equals(located.getMerchantId())
                || !Long.valueOf(locationId).equals(located.getLocationId())
                || !Long.valueOf(customerId).equals(located.getCustomerId())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        Long payOrderId = located.getPayOrderId();
        require(payOrderId != null && payOrderId > 0);

        // 2. 严格遵循防死锁锁序：按 SHOP ID 升序锁定同 PAY 下全部 SHOP → 锁 PAY → 锁目标 AfterSale。
        List<Order> shops = lockShops(merchant, payOrderId, shopId, locationId, customerId);
        Order targetShop = findTargetShop(shops, shopId);
        lockPositivePay(merchant, payOrderId, targetShop, shops);
        AfterSale sale = lockTargetSale(merchant, targetShop, afterSaleId);
        validateSale(targetShop, sale, 0L);

        LocalDateTime refundedAt = sale.getStatus() == REFUNDED ? sale.getRefundedAt() : LocalDateTime.now(clock);
        return settle(targetShop, sale, 0L, null, refundedAt);
    }

    private List<Order> lockShops(Long merchant, long payOrderId, long targetShopId,
                                  Long expectedLocationId, Long expectedCustomerId) {
        List<Order> candidates = orders.selectShopOrdersByPayId(payOrderId);
        require(candidates != null && !candidates.isEmpty());
        List<Order> ordered = new ArrayList<>(candidates.size());
        for (Order candidate : candidates) {
            require(candidate != null && candidate.getId() != null);
            ordered.add(candidate);
        }
        ordered.sort(Comparator.comparing(Order::getId));

        List<Order> shops = new ArrayList<>(ordered.size());
        Long previousId = null;
        boolean foundTarget = false;
        for (Order candidate : ordered) {
            require(!candidate.getId().equals(previousId));
            previousId = candidate.getId();
            Order locked = orders.selectShopOrderByIdForUpdate(candidate.getId());
            require(locked != null && merchant.equals(locked.getMerchantId())
                    && Long.valueOf(payOrderId).equals(locked.getParentOrderId())
                    && Long.valueOf(payOrderId).equals(locked.getPayOrderId())
                    && locked.getLocationId() != null && locked.getLocationId() > 0
                    && locked.getCustomerId() != null && locked.getCustomerId() > 0);
            if (locked.getId().equals(targetShopId)) {
                if (expectedLocationId != null && !expectedLocationId.equals(locked.getLocationId())
                        || expectedCustomerId != null && !expectedCustomerId.equals(locked.getCustomerId())) {
                    throw new BizException(ORDER_NOT_FOUND);
                }
                foundTarget = true;
            }
            shops.add(locked);
        }
        require(foundTarget);
        return shops;
    }

    private Order findTargetShop(List<Order> shops, long targetShopId) {
        return shops.stream()
                .filter(shop -> shop.getId().equals(targetShopId))
                .findFirst()
                .orElseThrow(() -> new BizException(ORDER_STATUS_CONFLICT));
    }

    private void lockPositivePay(Long merchant, long payOrderId, Order targetShop, List<Order> shops) {
        Order pay = orders.selectPayOrderByIdForUpdate(payOrderId);
        require(pay != null && pay.getLevel() == OrderLevel.PAY
                && merchant.equals(pay.getMerchantId())
                && Long.valueOf(payOrderId).equals(pay.getId())
                && pay.getParentOrderId() == null && pay.getPayOrderId() == null
                && pay.getReverseStatus() == null
                && pay.getPayAmount() != null && pay.getPayAmount() > 0
                && targetShop.getCustomerId().equals(pay.getCustomerId()));
        Long memberId = targetShop.getMemberId();
        require(memberId != null && memberId > 0 && memberId.equals(pay.getMemberId()));
        long remaining = pay.getPayAmount();
        for (Order shop : shops) {
            require(targetShop.getCustomerId().equals(shop.getCustomerId())
                    && memberId.equals(shop.getMemberId())
                    && shop.getPayAmount() != null && shop.getPayAmount() >= 0
                    && shop.getPayAmount() <= remaining);
            remaining -= shop.getPayAmount();
        }
        require(remaining == 0);
    }

    private AfterSale lockTargetSale(Long merchant, Order targetShop, long afterSaleId) {
        AfterSale sale = sales.selectForUpdate(afterSaleId, targetShop.getId(), targetShop.getLocationId());
        if (sale == null || !merchant.equals(sale.getMerchantId())
                || !targetShop.getId().equals(sale.getShopOrderId())
                || !targetShop.getLocationId().equals(sale.getLocationId())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        return sale;
    }

    private void validateSale(Order targetShop, AfterSale sale, long expectedRefundAmount) {
        require(sale.getRefundAmount() != null && sale.getRefundAmount() == expectedRefundAmount
                && StringUtils.hasText(sale.getAfterSaleNo())
                && sale.getRejectReason() == null
                && targetShop.getCustomerId().equals(sale.getCreatedBy()));
        if (sale.getType() == AfterSaleType.REFUND_ONLY) {
            require(sale.getReviewedBy() == null && sale.getReviewedAt() == null
                    && sale.getReturnCompanyCode() == null && sale.getReturnWaybillNo() == null);
        } else if (sale.getType() == AfterSaleType.RETURN_REFUND) {
            require(sale.getReviewedBy() != null && sale.getReviewedAt() != null
                    && StringUtils.hasText(sale.getReturnCompanyCode())
                    && StringUtils.hasText(sale.getReturnWaybillNo()));
        } else {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        AfterSaleTransition.advance(sale.getType(), sale.getStatus(), AfterSaleEvent.REFUND_SUCCESS);
        require((sale.getStatus() == REFUNDED) == (sale.getRefundedAt() != null));
    }

    private boolean settle(Order targetShop, AfterSale sale, long refundAmount, String refundNo,
                           LocalDateTime refundedAt) {
        long shopId = targetShop.getId();
        long locationId = targetShop.getLocationId();
        long customerId = targetShop.getCustomerId();
        long saleId = sale.getId();

        if (sale.getStatus() == REFUNDED) {
            require(refundedAt != null && refundedAt.equals(sale.getRefundedAt()));
            if (targetShop.getStatus() == OrderStatus.CLOSED) {
                closing.closeIfFullyRefunded(shopId, locationId, customerId, saleId);
            } else if (targetShop.getStatus() != OrderStatus.COMPLETED) {
                reviews.lockAndReview(shopId, locationId, customerId);
                closing.closeIfFullyRefunded(shopId, locationId, customerId, saleId);
            }
            return false;
        }

        // REFUNDING 首次结算：任一步失败整体回滚，确保重试安全。
        reviews.lockAndReview(shopId, locationId, customerId);
        require(refundedAt != null && sales.markRefunded(saleId, shopId, locationId, refundedAt, null) == 1);
        reviews.synchronize(shopId, locationId, customerId);
        stock.restore(shopId, locationId, customerId, saleId);
        usedPoints.restore(shopId, locationId, customerId, saleId);
        int revoked = earnedPoints.revoke(shopId, locationId, customerId, saleId);
        if (refundAmount == 0) {
            require(revoked == 0);
        }
        coupons.returnIfFullyRefunded(shopId, locationId, customerId, saleId);
        if (OrderFulfillmentType.PICKUP.name().equals(targetShop.getFulfillmentType())) {
            pickup.releaseIfFullyRefunded(shopId, locationId, customerId, saleId);
        } else {
            require(OrderFulfillmentType.EXPRESS.name().equals(targetShop.getFulfillmentType()));
            express.reconcileAfterRefund(shopId, locationId, customerId);
        }
        if (refundAmount > 0) {
            notifications.publishSucceeded(shopId, locationId, customerId, saleId);
        }
        audit(sale, refundAmount, refundNo, LocalDateTime.now(clock));
        closing.closeIfFullyRefunded(shopId, locationId, customerId, saleId);
        return true;
    }

    private void audit(AfterSale sale, long refundAmount, String refundNo, LocalDateTime now) {
        Map<String, Object> from = new LinkedHashMap<>();
        from.put("afterSaleId", Long.toString(sale.getId()));
        from.put("status", "REFUNDING");
        Map<String, Object> to = new LinkedHashMap<>();
        to.put("afterSaleId", Long.toString(sale.getId()));
        to.put("status", "REFUNDED");
        to.put("refundAmount", refundAmount);
        if (refundNo != null) {
            to.put("refundNo", refundNo);
        }
        var log = new OrderOperateLog();
        log.setId(ids.nextId());
        log.setOrderId(sale.getShopOrderId());
        log.setLevel(OrderLevel.SHOP);
        log.setOperateType("REFUND_SUCCESS");
        log.setOperatorType("SYSTEM");
        log.setFromContent(json.writeValueAsString(from));
        log.setToContent(json.writeValueAsString(to));
        log.setCreatedAt(now);
        require(logs.insertShopLog(log, sale.getLocationId()) == 1);
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }
}
