package com.chainstore.order.service.impl;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.auth.api.dto.CustomerAddressSnapshotDTO;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberApi;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.OrderPayApi;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.CheckoutBO;
import com.chainstore.order.bo.OrderCreationBO;
import com.chainstore.order.convert.OrderCreationConvert;
import com.chainstore.order.dto.OrderCreateReqDTO;
import com.chainstore.order.dto.OrderCreateRspDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.service.CartCheckoutService;
import com.chainstore.order.service.OrderCheckoutService;
import com.chainstore.order.service.OrderCreateService;
import com.chainstore.order.service.OrderCreationWriterService;
import com.chainstore.order.service.OrderOutboxService;
import com.chainstore.order.service.OrderReservationService;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantSettingApi;
import com.chainstore.store.api.PickupSlotApi;
import com.chainstore.store.api.dto.PickupSlot;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrderCreateServiceImpl implements OrderCreateService {

    private final MerchantApi merchants;
    private final MerchantSettingApi settings;
    private final MemberApi members;
    private final CustomerApi customers;
    private final OrderCheckoutService checkout;
    private final PickupSlotApi slots;
    private final SnowflakeIdGenerator ids;
    private final OrderNoGenerator numbers;
    private final OrderReservationService reservations;
    private final OrderCreationWriterService writer;
    private final CartCheckoutService carts;
    private final OrderPayApi payments;
    private final OrderOutboxService outbox;
    private final Clock clock;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public OrderCreateRspDTO create(String shopCode, long customerId, OrderCreateReqDTO request) {
        long merchantId = merchants.requireOpenShop(shopCode).id();
        return MerchantContext.callAs(merchantId, () -> placeOrder(customerId, request));
    }

    private OrderCreateRspDTO placeOrder(long customerId, OrderCreateReqDTO request) {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Shanghai"))
                .truncatedTo(ChronoUnit.MILLIS);
        long memberId = members.ensureMember(customerId);
        boolean express = request.getFulfillmentType() == OrderFulfillmentType.EXPRESS;
        CustomerAddressSnapshotDTO address = express ? customers.findAddressSnapshot(customerId, request.getAddressId())
                .orElseThrow(() -> new BizException(OrderErrorCode.SHIPPING_ADDRESS_REQUIRED)) : null;
        CheckoutBO result = checkout.prepare(customerId, OrderCreationConvert.checkout(request, address), now);
        if (result.isFulfillmentConflict()) {
            throw new BizException(OrderErrorCode.FULFILLMENT_CONFLICT);
        }
        PickupSlot slot = express ? null : requireSlot(request, result.getEarliestPickupTime());
        LocalDateTime expiredAt = now.plusMinutes(settings.currentReadOnly().unpaidCancelMinutes());
        OrderCreationBO creation = OrderCreationBO.builder()
                .payOrderId(ids.nextId()).payOrderNo(numbers.next())
                .shopOrderId(ids.nextId()).shopOrderNo(numbers.next())
                .customerId(customerId).memberId(memberId).storeId(request.getStoreId())
                .createdAt(now).expiredAt(expiredAt).fulfillmentType(request.getFulfillmentType())
                .pickupDate(slot == null ? null : slot.getDate())
                .pickupSlotStart(slot == null ? null : slot.getStart())
                .pickupSlotEnd(slot == null ? null : slot.getEnd())
                .shippingAddress(address).buyerRemark(request.getBuyerRemark()).checkout(result).build();
        reservations.reserve(OrderCreationConvert.reservation(creation, slot));
        writer.write(creation);
        carts.consume(customerId, result.getItems());
        if (result.getQuote().getTotals().payAmount() == 0) {
            payments.markPaid(creation.getPayOrderId(), now, null);
            return OrderCreationConvert.response(creation, OrderStatus.PAID);
        }
        if (!outbox.registerUnpaidTimeout(creation.getPayOrderId())) {
            throw new BizException(OrderErrorCode.ORDER_STATUS_CONFLICT);
        }
        return OrderCreationConvert.response(creation, OrderStatus.CREATED);
    }

    private PickupSlot requireSlot(OrderCreateReqDTO request, LocalDateTime earliest) {
        var date = request.getPickupDate();
        var start = request.getPickupSlotStart();
        var end = request.getPickupSlotEnd();
        new OrderFulfillmentTime(earliest, null).validatePickupSlot(date, start, end);
        if (date.getYear() > 9999) {
            throw new BizException(OrderErrorCode.PICKUP_SLOT_UNAVAILABLE);
        }
        return slots.listAvailable(request.getStoreId(), date.atTime(start), 1).stream()
                .filter(slot -> date.equals(slot.getDate()) && start.equals(slot.getStart()) && end.equals(slot.getEnd()))
                .findFirst().orElseThrow(() -> new BizException(OrderErrorCode.PICKUP_SLOT_UNAVAILABLE));
    }
}
