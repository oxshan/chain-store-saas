package com.chainstore.order.service.impl;

import static com.chainstore.member.api.PointsBizType.EARN_REVOKE;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.member.api.dto.PointsChangeDTO;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundEarnedPointsService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RefundEarnedPointsServiceImpl implements RefundEarnedPointsService {

    private final OrderAfterSaleService afterSales;
    private final OrderMapper orders;
    private final AfterSaleMapper sales;
    private final MemberApi members;
    private final PointsApi points;

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public int revoke(long shopId, long locationId, long customerId, long afterSaleId) {
        Long merchant = MerchantContext.require();
        if (shopId <= 0 || locationId <= 0 || customerId <= 0 || afterSaleId <= 0) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        // 1. 普通读定位目标 SHOP 及其 PAY，校验租户、门店与顾客归属。
        Order located = orders.selectShopOrderById(shopId, locationId);
        if (located == null || !merchant.equals(located.getMerchantId())
                || !Long.valueOf(locationId).equals(located.getLocationId())
                || !Long.valueOf(customerId).equals(located.getCustomerId())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        Long payOrderId = located.getPayOrderId();
        require(payOrderId != null && payOrderId > 0);

        // 2. 与 OrderPaidPointsServiceImpl 保持一致的锁序：按 SHOP ID 升序锁定同 PAY 下全部 SHOP，再锁 PAY。
        List<Order> shops = lockShops(merchant, payOrderId, shopId, locationId, customerId);
        Order targetShop = shops.stream().filter(s -> s.getId().equals(shopId)).findFirst()
                .orElseThrow(() -> new BizException(ORDER_STATUS_CONFLICT));
        Order pay = lockPayment(merchant, payOrderId, customerId, targetShop, shops);

        // 3. 复核目标 SHOP / ITEM 逆向状态并锁定同 PAY 下所有 SHOP 的售后历史及目标售后单。
        AfterSaleReviewBO review = afterSales.lockAndReview(shopId, locationId, customerId);
        require(review != null && review.getShop() != null && review.getItems() != null);
        List<List<AfterSale>> histories = new ArrayList<>(shops.size());
        for (Order shop : shops) {
            List<AfterSale> history = sales.selectHistoryForUpdate(shop.getId());
            require(history != null);
            histories.add(history);
        }
        AfterSale target = sales.selectForUpdate(afterSaleId, shopId, locationId);
        if (target == null || !merchant.equals(target.getMerchantId())
                || !targetShop.getId().equals(target.getShopOrderId())
                || !targetShop.getLocationId().equals(target.getLocationId())) {
            throw new BizException(ORDER_NOT_FOUND);
        }

        List<AfterSale> refunded = collectRefunded(merchant, pay.getPayAmount(), shopId, afterSaleId,
                shops, histories, target, review);
        long memberId = targetShop.getMemberId();
        checkSynchronized(targetShop, review, memberId);
        require(members.findMemberId(customerId).filter(original -> original == memberId).isPresent());

        // 4. 核对原 PAY 单赠分流水：正实付单缺少原赠分记录时绝不静默跳过；零实付单不允许存在正原赠分。
        OptionalInt originalEarned = points.findOriginalEarnedPoints(memberId, pay.getOrderNo());
        require(originalEarned != null);
        long payAmount = pay.getPayAmount();
        if (payAmount == 0) {
            if (originalEarned.isEmpty() || originalEarned.getAsInt() == 0) {
                return 0;
            }
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        require(originalEarned.isPresent());
        int original = originalEarned.getAsInt();
        require(original >= 0);
        if (original == 0) {
            return 0;
        }

        int revokePoints;
        try {
            revokePoints = RefundEarnedPointsCalculator.revokePoints(original, payAmount, refunded, afterSaleId);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (revokePoints == 0) {
            return 0;
        }

        PointsChangeDTO result = points.revokeEarned(memberId, revokePoints, "AFTER_SALE:" + afterSaleId);
        require(result != null && result.getMemberId() == memberId
                && result.getBizType() == EARN_REVOKE
                && result.getBalanceAfter() >= 0
                && result.getChangePoints() <= 0
                && result.getChangePoints() >= -revokePoints
                && (result.getChangePoints() == -revokePoints || result.getBalanceAfter() == 0));
        return -result.getChangePoints();
    }

    private List<Order> lockShops(Long merchant, Long payOrderId, long shopId, long locationId, long customerId) {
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
                    && payOrderId.equals(locked.getParentOrderId())
                    && payOrderId.equals(locked.getPayOrderId())
                    && locked.getLocationId() != null && locked.getLocationId() > 0);
            if (locked.getId().equals(shopId)) {
                if (!Long.valueOf(locationId).equals(locked.getLocationId())
                        || !Long.valueOf(customerId).equals(locked.getCustomerId())) {
                    throw new BizException(ORDER_NOT_FOUND);
                }
                foundTarget = true;
            }
            shops.add(locked);
        }
        require(foundTarget);
        return shops;
    }

    private Order lockPayment(Long merchant, Long payOrderId, long customerId, Order targetShop, List<Order> shops) {
        Order pay = orders.selectPayOrderByIdForUpdate(payOrderId);
        require(pay != null && pay.getLevel() == OrderLevel.PAY
                && merchant.equals(pay.getMerchantId()) && payOrderId.equals(pay.getId())
                && pay.getParentOrderId() == null && pay.getPayOrderId() == null
                && pay.getOrderNo() != null && !pay.getOrderNo().isBlank()
                && pay.getPayAmount() != null && pay.getPayAmount() >= 0
                && Long.valueOf(customerId).equals(pay.getCustomerId()));
        Long memberId = targetShop.getMemberId();
        require(memberId != null && memberId > 0 && memberId.equals(pay.getMemberId()));
        long remaining = pay.getPayAmount();
        for (Order shop : shops) {
            require(Long.valueOf(customerId).equals(shop.getCustomerId())
                    && memberId.equals(shop.getMemberId())
                    && shop.getPayAmount() != null && shop.getPayAmount() >= 0
                    && shop.getPayAmount() <= remaining);
            remaining -= shop.getPayAmount();
        }
        require(remaining == 0);
        return pay;
    }

    private List<AfterSale> collectRefunded(Long merchant, long payAmount, long shopId, long afterSaleId,
                                            List<Order> shops, List<List<AfterSale>> histories,
                                            AfterSale target, AfterSaleReviewBO review) {
        List<AfterSale> refunded = new ArrayList<>();
        Set<Long> seenSaleIds = new HashSet<>();
        AfterSale targetInHistory = null;
        long totalRefundedCash = 0;
        for (int i = 0; i < shops.size(); i++) {
            Order shop = shops.get(i);
            long shopRefundedCash = 0;
            for (AfterSale row : histories.get(i)) {
                require(row != null && row.getId() != null && seenSaleIds.add(row.getId())
                        && merchant.equals(row.getMerchantId())
                        && shop.getId().equals(row.getShopOrderId())
                        && shop.getLocationId().equals(row.getLocationId())
                        && row.getStatus() != null);
                if (shop.getId().equals(shopId) && row.getId().equals(afterSaleId)) {
                    targetInHistory = row;
                }
                if (row.getStatus() == AfterSaleStatus.REFUNDED) {
                    require(row.getRefundedAt() != null
                            && row.getRefundAmount() != null && row.getRefundAmount() >= 0
                            && row.getRefundAmount() <= shop.getPayAmount() - shopRefundedCash
                            && row.getRefundAmount() <= payAmount - totalRefundedCash);
                    shopRefundedCash += row.getRefundAmount();
                    totalRefundedCash += row.getRefundAmount();
                    refunded.add(row);
                }
            }
        }
        require(targetInHistory != null
                && target.getStatus() == AfterSaleStatus.REFUNDED
                && target.getStatus() == targetInHistory.getStatus()
                && target.getType() != null
                && target.getRefundedAt() != null
                && target.getRefundedAt().equals(targetInHistory.getRefundedAt())
                && target.getRefundAmount() != null && target.getRefundAmount() >= 0
                && target.getRefundAmount().equals(targetInHistory.getRefundAmount())
                && target.getRefundAmount() <= review.getShop().getRefundedAmount());
        return refunded;
    }

    private void checkSynchronized(Order shop, AfterSaleReviewBO review, long memberId) {
        require(shop.getQuantity() != null && shop.getQuantity() > 0
                && review.getShop().reverseStatus(shop.getQuantity()).equals(shop.getReverseStatus()));
        List<Order> items = orders.selectItemsByShopIdForUpdate(shop.getId(), shop.getLocationId());
        require(items != null && items.size() == review.getItems().size());
        Set<Long> seenItems = new HashSet<>(items.size());
        for (Order item : items) {
            require(item != null && item.getId() != null && seenItems.add(item.getId()));
            var progress = review.getItems().get(item.getId());
            require(Long.valueOf(memberId).equals(item.getMemberId()) && progress != null
                    && item.getQuantity() != null && item.getQuantity() > 0
                    && item.getRefundedQuantity() != null && item.getRefundedAmount() != null
                    && progress.getRefundedQuantity() == item.getRefundedQuantity()
                    && progress.getRefundedAmount() == item.getRefundedAmount()
                    && progress.reverseStatus(item.getQuantity()).equals(item.getReverseStatus()));
        }
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }
}
