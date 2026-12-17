package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.order.bo.AfterSaleProgressBO;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.bo.RefundQuoteBO;
import com.chainstore.order.bo.RefundQuoteLineBO;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.AfterSaleEligibilityService;
import com.chainstore.order.service.RefundQuoteService;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RefundQuoteServiceImpl implements RefundQuoteService {

    private final AfterSaleEligibilityService eligibility;
    private final OrderMapper orders;

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RefundQuoteBO quote(long shopId, long customerId, AfterSaleType type, List<AfterSaleSelectionBO> items) {
        var selection = items == null ? null : new ArrayList<>(items);
        var checked = eligibility.check(shopId, customerId, type, selection);
        var review = checked.getReview();
        Order shop = orders.selectShopOrderByIdForUpdate(shopId);
        var rows = orders.selectItemsByShopIdForUpdate(shopId, shop.getLocationId());
        Order pay = orders.selectPayOrderByIdForUpdate(shop.getPayOrderId());
        try {
            var snapshot = new RefundShop(limit(shop, review.getShop()), shop.getPayOrderId(), shop.getQuantity(),
                    shop.getFreightAmount(), review.getRefundedFreightAmount(), review.getPendingFreightAmount(),
                    rows.stream().map(row -> project(row, review.getItems().get(row.getId()))).toList());
            var request = selection.stream()
                    .map(line -> new RefundRequestLine(line.getItemOrderId(), line.getQuantity())).toList();
            var orderPayLimit = limit(pay, review.getShop());
            var allocation = RefundAllocationCalculator.calculate(snapshot, orderPayLimit, request);
            List<RefundQuoteLineBO> result = new ArrayList<>();
            int points = 0;
            for (var line : request) {
                var available = checked.getItems().get(line.itemOrderId());
                int quantity = switch (type) {
                    case REFUND_ONLY -> available.getRefundOnlyQuantity();
                    case RETURN_REFUND -> available.getReturnRefundQuantity();
                };
                var share = allocation.items().get(line.itemOrderId());
                points = Math.addExact(points, share.pointsUsed());
                result.add(new RefundQuoteLineBO(line.itemOrderId(), quantity, share.quantity(),
                        share.payAmount(), share.pointsUsed()));
            }
            return new RefundQuoteBO(List.copyOf(result), allocation.freightAmount(), allocation.refundAmount(), points);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }

    private static RefundLimit limit(Order order, AfterSaleProgressBO progress) {
        return new RefundLimit(order.getId(), order.getPayAmount(), progress.getRefundedAmount(),
                progress.getPendingAmount());
    }

    private static RefundItem project(Order item, AfterSaleProgressBO progress) {
        return new RefundItem(item.getParentOrderId(), item.getId(),
                cashAndPoints(item.getQuantity(), item.getPayAmount(), item.getPointsUsed()),
                cashAndPoints(progress.getRefundedQuantity(), progress.getRefundedAmount(), progress.getRefundedPoints()),
                cashAndPoints(progress.getPendingQuantity(), progress.getPendingAmount(), progress.getPendingPoints()));
    }

    private static RefundShare cashAndPoints(int quantity, long cash, int points) {
        return new RefundShare(quantity, cash, 0L, null, null, points, 0L, null);
    }
}
