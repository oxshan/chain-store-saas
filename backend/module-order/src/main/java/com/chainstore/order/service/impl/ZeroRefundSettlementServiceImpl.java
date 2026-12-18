package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDED;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDING;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.AfterSaleApplicationBO;
import com.chainstore.order.bo.AfterSaleReceiptBO;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.bo.AfterSaleRowBO;
import com.chainstore.order.enums.AfterSaleEvent;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.AfterSaleQueryMapper;
import com.chainstore.order.mapper.AfterSaleReceiptMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.mapper.RefundCloseMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.ExpressRefundService;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundCloseService;
import com.chainstore.order.service.RefundCouponService;
import com.chainstore.order.service.RefundPickupService;
import com.chainstore.order.service.RefundStockService;
import com.chainstore.order.service.RefundUsedPointsService;
import com.chainstore.order.service.ZeroRefundSettlementService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class ZeroRefundSettlementServiceImpl implements ZeroRefundSettlementService {

    private final OrderMapper orders;
    private final RefundCloseMapper closingOrders;
    private final AfterSaleMapper sales;
    private final AfterSaleReceiptMapper receipts;
    private final AfterSaleQueryMapper queries;
    private final ShipmentApi shipments;
    private final OrderAfterSaleService reviews;
    private final RefundStockService stock;
    private final RefundUsedPointsService points;
    private final RefundCouponService coupons;
    private final RefundPickupService pickup;
    private final ExpressRefundService express;
    private final RefundCloseService closing;
    private final OrderOperateLogMapper logs;
    private final SnowflakeIdGenerator ids;
    private final Clock clock;

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public boolean settleApplication(long shopId, long locationId, long customerId, AfterSaleApplicationBO application) {
        Order shop = lockShop(shopId, locationId, customerId);
        require(application != null && application.isInitiateRefund() && application.getStatus() == REFUNDING
                && Long.valueOf(0).equals(application.getRefundAmount()));
        var sale = lockSale(shop, application.getPayOrderId(), application.getAfterSaleId());
        require(sale.getType() == AfterSaleType.REFUND_ONLY && sale.getAfterSaleNo().equals(application.getAfterSaleNo())
                && sale.getRefundPoints() == application.getRefundPoints()
                && sale.getReviewedBy() == null && sale.getReviewedAt() == null
                && sale.getReturnCompanyCode() == null && sale.getReturnWaybillNo() == null);
        return settle(shop, sale);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public boolean settleReceipt(long shopId, long locationId, long customerId, AfterSaleReceiptBO receipt) {
        Order shop = lockShop(shopId, locationId, customerId);
        require(receipt != null && receipt.isInitiateRefund() && Long.valueOf(0).equals(receipt.getRefundAmount()));
        var sale = lockSale(shop, receipt.getPayOrderId(), receipt.getAfterSaleId());
        require(sale.getType() == AfterSaleType.RETURN_REFUND && sale.getReviewedBy() != null
                && sale.getReviewedAt() != null && StringUtils.hasText(sale.getReturnCompanyCode())
                && StringUtils.hasText(sale.getReturnWaybillNo()));
        var shipment = shipments.findReturnShipment(shopId, sale.getId())
                .orElseThrow(() -> new BizException(ORDER_STATUS_CONFLICT));
        require(shop.getCustomerId().equals(shipment.getShippedBy()));
        AfterSaleQueryChecks.shipment(sale, queries.lines(List.of(sale.getId())), shipment);
        return settle(shop, sale);
    }

    private Order lockShop(long shopId, long locationId, long customerId) {
        Long merchant = MerchantContext.require();
        require(!TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                && Objects.equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),
                        Isolation.READ_COMMITTED.value()));
        Order shop = orders.selectShopOrderByIdForUpdate(shopId);
        if (shop == null || !merchant.equals(shop.getMerchantId()) || locationId <= 0
                || !Long.valueOf(locationId).equals(shop.getLocationId()) || shop.getCustomerId() != customerId) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        return shop;
    }

    private AfterSaleRowBO lockSale(Order shop, Long payId, Long saleId) {
        require(payId != null && payId.equals(shop.getPayOrderId()) && saleId != null);
        // 按 SHOP → 全部 ITEM → PAY → 售后顺序加锁，正实付单的零现金行仍需核对赠分。
        var items = closingOrders.lockItems(shop.getId());
        Order pay = orders.selectPayOrderByIdForUpdate(payId);
        requireZeroPayment(shop, pay);
        require(shop.getMerchantId().equals(pay.getMerchantId()) && shop.getCustomerId().equals(pay.getCustomerId())
                && pay.getParentOrderId() == null && pay.getPayOrderId() == null && pay.getReverseStatus() == null);
        var shops = orders.selectShopOrdersByPayId(payId);
        require(shops.size() == 1 && shop.getId().equals(shops.getFirst().getId()));
        var sale = receipts.lockSale(saleId, shop);
        if (sale == null || !shop.getMerchantId().equals(sale.getMerchantId())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        require(Long.valueOf(0).equals(sale.getRefundAmount()) && StringUtils.hasText(sale.getAfterSaleNo())
                && sale.getRejectReason() == null && shop.getCustomerId().equals(sale.getCreatedBy()));
        AfterSaleTransition.advance(sale.getType(), sale.getStatus(), AfterSaleEvent.REFUND_SUCCESS);
        require((sale.getStatus() == REFUNDED) == (sale.getRefundedAt() != null));
        if (shop.getStatus() == OrderStatus.CLOSED) {
            require(sale.getStatus() == REFUNDED);
        } else {
            var review = reviews.lockAndReview(shop.getId(), shop.getLocationId(), shop.getCustomerId());
            verifyShares(shop, items, review);
        }
        return sale;
    }

    static void requireZeroPayment(Order shop, Order pay) {
        require(pay != null && Long.valueOf(0).equals(pay.getPayAmount()) && Long.valueOf(0).equals(shop.getPayAmount()));
    }

    private static void verifyShares(Order shop, List<Order> items, AfterSaleReviewBO review) {
        require(items.size() == review.getItems().size()
                && review.getShop().reverseStatus(shop.getQuantity()).equals(shop.getReverseStatus()));
        for (Order item : items) {
            var row = review.getItems().get(item.getId());
            require(row != null && row.getRefundedQuantity() == item.getRefundedQuantity()
                    && row.getRefundedAmount() == item.getRefundedAmount()
                    && row.reverseStatus(item.getQuantity()).equals(item.getReverseStatus()));
            var original = new RefundShare(item.getQuantity(), 0L, 0L, null, null, item.getPointsUsed(), 0L, null);
            int quantity = row.getRefundedQuantity();
            require(original.cumulative(quantity).pointsUsed() == row.getRefundedPoints()
                    && original.cumulative(quantity + row.getPendingQuantity()).pointsUsed()
                    == row.getRefundedPoints() + row.getPendingPoints());
        }
    }

    private boolean settle(Order shop, AfterSaleRowBO sale) {
        long shopId = shop.getId();
        long locationId = shop.getLocationId();
        long customerId = shop.getCustomerId();
        long saleId = sale.getId();
        if (sale.getStatus() == REFUNDED) {
            // 已关单时由关单服务只读复核三级终态，禁止重跑权益和履约。
            if (shop.getStatus() == OrderStatus.CLOSED) {
                closing.closeIfFullyRefunded(shopId, locationId, customerId, saleId);
            }
            return false;
        }
        var now = LocalDateTime.now(clock);
        require(sales.markRefunded(saleId, shopId, locationId, now, null) == 1);
        reviews.synchronize(shopId, locationId, customerId);
        stock.restore(shopId, locationId, customerId, saleId);
        points.restore(shopId, locationId, customerId, saleId);
        coupons.returnIfFullyRefunded(shopId, locationId, customerId, saleId);
        if (OrderFulfillmentType.PICKUP.name().equals(shop.getFulfillmentType())) {
            pickup.releaseIfFullyRefunded(shopId, locationId, customerId, saleId);
        } else {
            require(OrderFulfillmentType.EXPRESS.name().equals(shop.getFulfillmentType()));
            express.reconcileAfterRefund(shopId, locationId, customerId);
        }
        audit(sale, now);
        closing.closeIfFullyRefunded(shopId, locationId, customerId, saleId);
        return true;
    }

    private void audit(AfterSaleRowBO sale, LocalDateTime now) {
        var log = new OrderOperateLog();
        log.setId(ids.nextId());
        log.setOrderId(sale.getShopOrderId());
        log.setLevel(OrderLevel.SHOP);
        log.setOperateType("REFUND_SUCCESS");
        log.setOperatorType("SYSTEM");
        log.setFromContent("{\"afterSaleId\":\"%s\",\"status\":\"REFUNDING\"}".formatted(sale.getId()));
        log.setToContent("{\"afterSaleId\":\"%s\",\"status\":\"REFUNDED\",\"refundAmount\":0}".formatted(sale.getId()));
        log.setCreatedAt(now);
        require(logs.insertShopLog(log, sale.getLocationId()) == 1);
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }
}
