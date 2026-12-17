package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.convert.OrderPickupConvert.RECEIVE_TYPE_PICKUP_VERIFY;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundPickupService;
import com.chainstore.store.api.PickupSlotApi;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RefundPickupServiceImpl implements RefundPickupService {

    private final OrderAfterSaleService afterSales;
    private final OrderMapper orders;
    private final AfterSaleMapper sales;
    private final PickupCodeApi codes;
    private final PickupSlotApi slots;

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void releaseIfFullyRefunded(long shopId, long locationId, long customerId, long afterSaleId) {
        Long merchant = MerchantContext.require();
        var review = afterSales.lockAndReview(shopId, locationId, customerId);
        Order shop = orders.selectShopOrderByIdForUpdate(shopId);
        if (shop == null || !merchant.equals(shop.getMerchantId()) || locationId <= 0
                || !Long.valueOf(locationId).equals(shop.getLocationId()) || shop.getCustomerId() != customerId) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        var sale = sales.selectForUpdate(afterSaleId, shopId, locationId);
        if (sale == null || !merchant.equals(sale.getMerchantId()) || !shop.getId().equals(sale.getShopOrderId())
                || !shop.getLocationId().equals(sale.getLocationId())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        require(sale.getStatus() == AfterSaleStatus.REFUNDED && sale.getRefundedAt() != null
                && sale.getType() != null && sale.getAfterSaleNo() != null && !sale.getAfterSaleNo().isBlank());
        if (OrderFulfillmentType.EXPRESS.name().equals(shop.getFulfillmentType())) {
            return;
        }
        require(OrderFulfillmentType.PICKUP.name().equals(shop.getFulfillmentType()));
        verifySynchronized(shop, review);
        var total = review.getShop();
        if (total.getPendingQuantity() > 0 || total.getRefundedQuantity() < shop.getQuantity()) {
            return;
        }
        require(total.getRefundedQuantity() == shop.getQuantity() && total.getRefundedAmount() == shop.getPayAmount()
                && total.getRefundedPoints() == shop.getPointsUsed()
                && review.getRefundedFreightAmount() == shop.getFreightAmount());
        releaseUnused(shop);
    }

    private void verifySynchronized(Order shop, AfterSaleReviewBO review) {
        require(review.getShop().reverseStatus(shop.getQuantity()).equals(shop.getReverseStatus()));
        var items = orders.selectItemsByShopIdForUpdate(shop.getId(), shop.getLocationId());
        require(items.size() == review.getItems().size());
        for (Order item : items) {
            var row = review.getItems().get(item.getId());
            require(row != null && row.getRefundedQuantity() == item.getRefundedQuantity()
                    && row.getRefundedAmount() == item.getRefundedAmount()
                    && row.reverseStatus(item.getQuantity()).equals(item.getReverseStatus())
                    && (item.getStatus() == shop.getStatus()
                        || item.getStatus() == OrderStatus.CLOSED && row.getRefundedQuantity() == item.getQuantity())
                    && Objects.equals(item.getReceiveTime(), shop.getReceiveTime())
                    && Objects.equals(item.getReceiveType(), shop.getReceiveType()));
        }
    }

    private void releaseUnused(Order shop) {
        require(shop.getOrderNo() != null && !shop.getOrderNo().isBlank());
        PickupCodeDTO code = originalCode(shop);
        if (code.getStatus() == PickupCodeStatus.USED) {
            require(shop.getStatus() == OrderStatus.RECEIVED && RECEIVE_TYPE_PICKUP_VERIFY.equals(shop.getReceiveType())
                    && shop.getReceiveTime() != null && shop.getReceiveTime().equals(code.getVerifiedAt())
                    && code.getVerifiedBy() != null);
            return;
        }
        require(shop.getStatus() == OrderStatus.PAID && shop.getReceiveTime() == null && shop.getReceiveType() == null);
        if (code.getStatus() == PickupCodeStatus.UNUSED) {
            codes.voidByShopOrderId(shop.getId());
            code = originalCode(shop);
        }
        require(code.getStatus() == PickupCodeStatus.VOID);
        slots.release(shop.getOrderNo());
    }

    private PickupCodeDTO originalCode(Order shop) {
        Long location = shop.getPickupLocationId() == null ? shop.getLocationId() : shop.getPickupLocationId();
        var code = codes.findByShopOrderId(shop.getId()).orElseThrow(() -> new BizException(ORDER_STATUS_CONFLICT));
        require(shop.getId().equals(code.getShopOrderId()) && location > 0 && location.equals(code.getLocationId()));
        require(code.getStatus() == PickupCodeStatus.USED || code.getVerifiedAt() == null && code.getVerifiedBy() == null);
        return code;
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }
}
