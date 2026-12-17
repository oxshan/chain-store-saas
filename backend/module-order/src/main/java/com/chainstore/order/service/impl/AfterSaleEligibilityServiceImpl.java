package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.convert.OrderPickupConvert.RECEIVE_TYPE_PICKUP_VERIFY;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.AfterSaleAvailabilityBO;
import com.chainstore.order.bo.AfterSaleEligibilityBO;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.AfterSaleEligibilityService;
import com.chainstore.order.service.OrderAfterSaleService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
@RequiredArgsConstructor
public class AfterSaleEligibilityServiceImpl implements AfterSaleEligibilityService {

    private final OrderMapper orders;
    private final OrderAfterSaleService afterSales;
    private final AfterSaleMapper sales;
    private final AfterSaleItemMapper lines;
    private final ShipmentApi shipments;
    private final PickupCodeApi codes;
    private final Clock clock;

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AfterSaleEligibilityBO inspect(long shopId, long customerId) {
        return load(shopId, customerId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AfterSaleEligibilityBO check(long shopId, long customerId, AfterSaleType type,
                                        List<AfterSaleSelectionBO> items) {
        var result = load(shopId, customerId);
        AfterSaleEligibility.validate(result.getItems(), type, items);
        return result;
    }

    private AfterSaleEligibilityBO load(long shopId, long customerId) {
        MerchantContext.require();
        require(Objects.equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),
                Isolation.READ_COMMITTED.value()));
        Order shop = orders.selectShopOrderByIdForUpdate(shopId);
        if (shop == null || !Boolean.TRUE.equals(shop.getVisible()) || !Objects.equals(shop.getCustomerId(), customerId)
                || shop.getLocationId() == null) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        var review = afterSales.lockAndReview(shopId, shop.getLocationId(), customerId);
        var items = orders.selectItemsByShopIdForUpdate(shopId, shop.getLocationId());
        var delivered = shipments.sumShippedQtyByShopOrderId(shopId);
        boolean verified = false;
        if (OrderFulfillmentType.PICKUP.name().equals(shop.getFulfillmentType())) {
            require(delivered.isEmpty());
            verified = verifyPickup(shop, items, review);
        } else {
            require(OrderFulfillmentType.EXPRESS.name().equals(shop.getFulfillmentType())
                    && !RECEIVE_TYPE_PICKUP_VERIFY.equals(shop.getReceiveType()));
        }
        Map<Long, Integer> reserved = verified ? Map.of() : FulfillmentReservations.calculate(shop, items,
                sales.selectHistoryForUpdate(shopId), lines.selectHistoryForUpdate(shopId), review, delivered)
                .getReserved();
        Map<Long, AfterSaleAvailabilityBO> result = new HashMap<>();
        for (Order item : items) {
            Long id = item.getId();
            require(shop.getFulfillmentType().equals(item.getFulfillmentType()));
            var row = AfterSaleEligibility.availability(item.getQuantity(), review.getItems().get(id),
                    delivered.getOrDefault(id, 0), reserved.getOrDefault(id, 0), verified);
            if (!verified && (shop.getStatus() != OrderStatus.PAID || item.getStatus() != OrderStatus.PAID)) {
                require(row.getUnfulfilledRemaining() == 0);
            }
            result.put(id, row);
        }
        AfterSaleEligibility.checkDeadline(shop, LocalDateTime.now(clock));
        return new AfterSaleEligibilityBO(review, Map.copyOf(result));
    }

    private boolean verifyPickup(Order shop, List<Order> items, AfterSaleReviewBO review) {
        var code = codes.findByShopOrderId(shop.getId()).orElseThrow(() -> new BizException(ORDER_STATUS_CONFLICT));
        Long location = shop.getPickupLocationId() == null ? shop.getLocationId() : shop.getPickupLocationId();
        require(shop.getId().equals(code.getShopOrderId()) && location.equals(code.getLocationId())
                && review.getShop().reverseStatus(shop.getQuantity()).equals(shop.getReverseStatus()));
        for (Order item : items) {
            var progress = review.getItems().get(item.getId());
            require(progress.reverseStatus(item.getQuantity()).equals(item.getReverseStatus())
                    && progress.getRefundedQuantity() == item.getRefundedQuantity()
                    && progress.getRefundedAmount() == item.getRefundedAmount()
                    && (item.getStatus() == shop.getStatus() || item.getStatus() == OrderStatus.CLOSED)
                    && Objects.equals(shop.getReceiveTime(), item.getReceiveTime())
                    && Objects.equals(shop.getReceiveType(), item.getReceiveType()));
        }
        if (shop.getStatus() == OrderStatus.RECEIVED) {
            require(code.getStatus() == PickupCodeStatus.USED && code.getVerifiedBy() != null
                    && RECEIVE_TYPE_PICKUP_VERIFY.equals(shop.getReceiveType())
                    && shop.getReceiveTime() != null && shop.getReceiveTime().equals(code.getVerifiedAt()));
            return true;
        }
        require(shop.getStatus() == OrderStatus.PAID && shop.getReceiveTime() == null && shop.getReceiveType() == null
                && code.getVerifiedAt() == null && code.getVerifiedBy() == null
                && (code.getStatus() == PickupCodeStatus.UNUSED || code.getStatus() == PickupCodeStatus.VOID
                    && review.getShop().getRefundedQuantity() == shop.getQuantity()));
        return false;
    }

    private static void require(boolean condition) {
        if (!condition) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }
}
