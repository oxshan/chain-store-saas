package com.chainstore.order.service.impl;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.common.notification.NotificationPublisher;
import com.chainstore.common.sms.SmsTemplate;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.api.event.OrderPaidEvent;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderPaidFulfillmentService;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 支付成功后自提核销码生成与通知登记实现。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderPaidFulfillmentServiceImpl implements OrderPaidFulfillmentService {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final OrderMapper orderMapper;
    private final PickupCodeApi pickupCodeApi;
    private final StoreLocationApi storeLocationApi;
    private final CustomerApi customerApi;
    private final NotificationPublisher notificationPublisher;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    @Override
    public void handleOrderPaid(OrderPaidEvent event) {
        if (event == null || event.getMerchantId() == null || event.getPayOrderId() == null) {
            log.warn("忽略无效的 order-paid 事件: {}", event);
            return;
        }
        MerchantContext.runAs(event.getMerchantId(),
                () -> transactionTemplate.executeWithoutResult(status -> processInMerchant(event.getPayOrderId())));
    }

    private void processInMerchant(long payOrderId) {
        List<Order> shops = orderMapper.selectShopOrdersByPayId(payOrderId);
        List<Order> pickupShops = shops.stream()
                .filter(shop -> OrderFulfillmentType.PICKUP.name().equals(shop.getFulfillmentType()))
                .filter(shop -> shop.getStatus() == OrderStatus.PAID)
                .toList();
        if (pickupShops.isEmpty()) {
            return;
        }

        Set<Long> locationIds = pickupShops.stream()
                .map(OrderPaidFulfillmentServiceImpl::effectivePickupLocationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> storeNames = locationIds.isEmpty()
                ? Map.of()
                : storeLocationApi.findByIds(locationIds).stream()
                        .collect(Collectors.toMap(LocationInfo::getId, LocationInfo::getName, (a, b) -> a));

        LocalDateTime now = LocalDateTime.now(clock);
        for (Order shop : pickupShops) {
            Long pickupLocationId = effectivePickupLocationId(shop);
            if (pickupLocationId == null) {
                log.warn("自提店铺单缺少取货门店 ID，跳过核销码生成: shopOrderId={}", shop.getId());
                continue;
            }
            PickupCodeDTO pickupCode = pickupCodeApi.createForOrder(shop.getId(), pickupLocationId);
            Optional<String> phoneOpt = customerApi.findNotificationPhone(shop.getCustomerId());
            if (phoneOpt.isEmpty()) {
                log.warn("顾客无可用通知手机号，跳过自提短信登记: shopOrderId={}", shop.getId());
                continue;
            }
            String receiverPhone = phoneOpt.get();
            String storeName = storeNames.getOrDefault(pickupLocationId, "自提门店");
            String pickupTime = formatPickupTime(shop);
            Map<String, String> params = Map.of(
                    "storeName", storeName,
                    "pickupTime", pickupTime,
                    "pickupCode", pickupCode.getCode());

            notificationPublisher.publish(
                    "pickup-paid:" + shop.getOrderNo(),
                    receiverPhone,
                    SmsTemplate.PICKUP_ORDER_PAID,
                    params);

            if (shop.getPickupDate() != null && shop.getPickupSlotStart() != null) {
                LocalDateTime pickupStart = LocalDateTime.of(shop.getPickupDate(), shop.getPickupSlotStart());
                LocalDateTime reminderAt = pickupStart.minusHours(1);
                if (reminderAt.isAfter(now)) {
                    notificationPublisher.publishAt(
                            "pickup-remind:" + shop.getOrderNo(),
                            receiverPhone,
                            SmsTemplate.PICKUP_REMINDER,
                            params,
                            reminderAt);
                }
            }
        }
    }

    private static Long effectivePickupLocationId(Order shop) {
        return shop.getPickupLocationId() != null ? shop.getPickupLocationId() : shop.getLocationId();
    }

    static String formatPickupTime(Order shop) {
        if (shop.getPickupDate() == null) {
            return "预约取货时段";
        }
        String date = DATE_FMT.format(shop.getPickupDate());
        if (shop.getPickupSlotStart() != null && shop.getPickupSlotEnd() != null) {
            return date + " " + TIME_FMT.format(shop.getPickupSlotStart())
                    + "-" + TIME_FMT.format(shop.getPickupSlotEnd());
        }
        if (shop.getPickupSlotStart() != null) {
            return date + " " + TIME_FMT.format(shop.getPickupSlotStart());
        }
        return date;
    }
}
