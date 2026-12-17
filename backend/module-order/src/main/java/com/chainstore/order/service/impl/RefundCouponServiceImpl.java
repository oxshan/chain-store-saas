package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.marketing.api.MemberCouponApi;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.convert.OrderPromotionConvert;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundCouponService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class RefundCouponServiceImpl implements RefundCouponService {

    private final OrderAfterSaleService afterSales;
    private final OrderMapper orders;
    private final AfterSaleMapper sales;
    private final MemberCouponApi coupons;
    private final JsonMapper json;

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void returnIfFullyRefunded(long shopId, long locationId, long customerId, long afterSaleId) {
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
        verifySynchronized(shop, review);
        var total = review.getShop();
        if (total.getPendingQuantity() > 0 || total.getRefundedQuantity() < shop.getQuantity()) {
            return;
        }
        require(total.getRefundedQuantity() == shop.getQuantity() && total.getRefundedAmount() == shop.getPayAmount()
                && total.getRefundedPoints() == shop.getPointsUsed()
                && review.getRefundedFreightAmount() == shop.getFreightAmount());
        Long couponId = OrderPromotionConvert.memberCouponId(json, shop.getPromotionDetail());
        if (couponId != null) {
            coupons.returnUsed(couponId, shopId);
        }
    }

    private void verifySynchronized(Order shop, AfterSaleReviewBO review) {
        require(review.getShop().reverseStatus(shop.getQuantity()).equals(shop.getReverseStatus()));
        var items = orders.selectItemsByShopIdForUpdate(shop.getId(), shop.getLocationId());
        require(items.size() == review.getItems().size());
        for (Order item : items) {
            var row = review.getItems().get(item.getId());
            require(row != null && row.getRefundedQuantity() == item.getRefundedQuantity()
                    && row.getRefundedAmount() == item.getRefundedAmount()
                    && row.reverseStatus(item.getQuantity()).equals(item.getReverseStatus()));
        }
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }
}
