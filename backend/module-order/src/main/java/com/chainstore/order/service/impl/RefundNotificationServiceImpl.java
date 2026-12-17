package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.common.error.BizException;
import com.chainstore.common.notification.NotificationPublisher;
import com.chainstore.common.sms.SmsTemplate;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundNotificationService;
import java.math.BigDecimal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class RefundNotificationServiceImpl implements RefundNotificationService {

    private final OrderAfterSaleService afterSales;
    private final OrderMapper orders;
    private final AfterSaleMapper sales;
    private final CustomerApi customers;
    private final NotificationPublisher notifications;

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void publishSucceeded(long shopId, long locationId, long customerId, long afterSaleId) {
        Long merchant = MerchantContext.require();
        var review = afterSales.lockAndReview(shopId, locationId, customerId);
        Order shop = orders.selectShopOrderByIdForUpdate(shopId);
        if (shop == null || !merchant.equals(shop.getMerchantId()) || locationId <= 0
                || !Long.valueOf(locationId).equals(shop.getLocationId())
                || !Long.valueOf(customerId).equals(shop.getCustomerId())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        var sale = sales.selectForUpdate(afterSaleId, shopId, locationId);
        if (sale == null || !merchant.equals(sale.getMerchantId()) || !shop.getId().equals(sale.getShopOrderId())
                || !shop.getLocationId().equals(sale.getLocationId())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        Long cash = sale.getRefundAmount();
        if (sale.getStatus() != AfterSaleStatus.REFUNDED || sale.getRefundedAt() == null
                || sale.getType() == null || sale.getAfterSaleNo() == null || sale.getAfterSaleNo().isBlank()
                || cash == null || cash < 0) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        verifySynchronized(shop, review);
        if (cash == 0) {
            return;
        }
        var phone = customers.findNotificationPhone(shop.getCustomerId());
        if (phone.isEmpty()) {
            log.warn("顾客无可用通知手机号，跳过退款成功短信登记，售后单 ID 为 {}", afterSaleId);
            return;
        }
        notifications.publish("refund-succeeded:" + merchant + ":" + afterSaleId, phone.get(),
                SmsTemplate.REFUND_SUCCEEDED, Map.of("amount", BigDecimal.valueOf(cash, 2).toPlainString()));
    }

    private void verifySynchronized(Order shop, AfterSaleReviewBO review) {
        var items = orders.selectItemsByShopIdForUpdate(shop.getId(), shop.getLocationId());
        if (!review.getShop().reverseStatus(shop.getQuantity()).equals(shop.getReverseStatus())
                || items.size() != review.getItems().size()) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        for (Order item : items) {
            var row = review.getItems().get(item.getId());
            if (row == null || row.getRefundedQuantity() != item.getRefundedQuantity()
                    || row.getRefundedAmount() != item.getRefundedAmount()
                    || !row.reverseStatus(item.getQuantity()).equals(item.getReverseStatus())) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
        }
    }
}
