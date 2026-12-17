package com.chainstore.order.service.impl;

import static com.chainstore.member.api.PointsBizType.USE_RETURN;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundUsedPointsService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RefundUsedPointsServiceImpl implements RefundUsedPointsService {

    private final OrderAfterSaleService afterSales;
    private final OrderMapper orders;
    private final AfterSaleMapper sales;
    private final MemberApi members;
    private final PointsApi points;

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void restore(long shopId, long locationId, long customerId, long afterSaleId) {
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
        require(sale.getStatus() == AfterSaleStatus.REFUNDED && sale.getRefundedAt() != null && sale.getType() != null
                && sale.getRefundPoints() != null && sale.getRefundPoints() >= 0
                && sale.getRefundPoints() <= review.getShop().getRefundedPoints());
        checkSynchronized(shop, review);
        int refundPoints = sale.getRefundPoints();
        if (refundPoints == 0) {
            return;
        }
        long memberId = shop.getMemberId();
        require(members.findMemberId(customerId).filter(original -> original == memberId).isPresent());
        var result = points.returnUsed(memberId, refundPoints, "AFTER_SALE:" + afterSaleId);
        require(result != null && result.getMemberId() == memberId && result.getBizType() == USE_RETURN
                && result.getChangePoints() == refundPoints);
    }

    private void checkSynchronized(Order shop, AfterSaleReviewBO review) {
        require(review.getShop().reverseStatus(shop.getQuantity()).equals(shop.getReverseStatus()));
        Long memberId = shop.getMemberId();
        Order pay = orders.selectPayOrderByIdForUpdate(shop.getPayOrderId());
        require(memberId != null && memberId > 0 && pay != null && memberId.equals(pay.getMemberId()));
        var items = orders.selectItemsByShopIdForUpdate(shop.getId(), shop.getLocationId());
        require(items.size() == review.getItems().size());
        for (Order item : items) {
            var progress = review.getItems().get(item.getId());
            require(memberId.equals(item.getMemberId()) && progress != null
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
