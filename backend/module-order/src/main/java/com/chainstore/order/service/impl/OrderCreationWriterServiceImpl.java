package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.api.OrderErrorCode.QUOTE_INVALID;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.OrderCreationBO;
import com.chainstore.order.convert.OrderCreationConvert;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.mapper.OrderAddressMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.CheckoutItemSnapshotService;
import com.chainstore.order.service.OrderCreationWriterService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrderCreationWriterServiceImpl implements OrderCreationWriterService {

    private final OrderMapper orders;
    private final OrderAddressMapper addresses;
    private final OrderOperateLogMapper logs;
    private final CheckoutItemSnapshotService snapshots;
    private final SnowflakeIdGenerator ids;
    private final OrderNoGenerator numbers;

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void write(OrderCreationBO creation) {
        MerchantContext.require();
        validate(creation);
        try {
            insert(OrderCreationConvert.pay(creation));
            Order shop = OrderCreationConvert.shop(creation);
            insert(shop);
            var items = creation.getCheckout().getItems();
            for (int index = 0; index < items.size(); index++) {
                long snapshotId = snapshots.getOrCreate(items.get(index));
                insert(OrderCreationConvert.item(creation, index, ids.nextId(), numbers.next(), snapshotId));
            }
            if (creation.getFulfillmentType() == OrderFulfillmentType.EXPRESS) {
                var address = OrderCreationConvert.address(creation, ids.nextId());
                requireOne(addresses.insertShopAddress(address, shop.getLocationId()));
            }
        } catch (DuplicateKeyException conflict) {
            throw BizException.withCause(ORDER_STATUS_CONFLICT, conflict);
        }
    }

    private void insert(Order order) {
        requireOne(switch (order.getLevel()) {
            case PAY -> orders.insertPayOrder(order);
            case SHOP -> orders.insertShopOrder(order);
            case ITEM -> orders.insertItemOrder(order);
        });
        var log = OrderCreationConvert.created(order, ids.nextId());
        requireOne(switch (order.getLevel()) {
            case PAY -> logs.insertPayLog(log);
            case SHOP -> logs.insertShopLog(log, order.getLocationId());
            case ITEM -> logs.insertItemLog(log, order.getLocationId());
        });
    }

    private static void requireOne(int rows) {
        if (rows != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }

    private static void validate(OrderCreationBO creation) {
        if (creation == null || creation.getCheckout() == null || creation.getFulfillmentType() == null
                || !positive(creation.getCustomerId(), creation.getMemberId(), creation.getStoreId(),
                        creation.getCheckout().getStockLocationId(), creation.getPayOrderId(), creation.getShopOrderId())
                || creation.getPayOrderId().equals(creation.getShopOrderId())
                || creation.getPayOrderNo() == null || !creation.getPayOrderNo().matches("[0-9]{18}")
                || creation.getShopOrderNo() == null || !creation.getShopOrderNo().matches("[0-9]{18}")
                || creation.getPayOrderNo().equals(creation.getShopOrderNo())
                || creation.getCreatedAt() == null || creation.getExpiredAt() == null
                || !creation.getExpiredAt().isAfter(creation.getCreatedAt())) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        var checkout = creation.getCheckout();
        if (checkout.isFulfillmentConflict()) {
            throw new BizException(OrderErrorCode.FULFILLMENT_CONFLICT);
        }
        boolean pickup = creation.getFulfillmentType() == OrderFulfillmentType.PICKUP;
        if (pickup ? checkout.getExpectedShipDate() != null : checkout.getEarliestPickupTime() != null) {
            throw new BizException(OrderErrorCode.FULFILLMENT_CONFLICT);
        }
        if (pickup) {
            if (checkout.getEarliestPickupTime() == null) {
                throw new BizException(OrderErrorCode.PICKUP_SLOT_REQUIRED);
            }
            new OrderFulfillmentTime(checkout.getEarliestPickupTime(), null).validatePickupSlot(
                    creation.getPickupDate(), creation.getPickupSlotStart(), creation.getPickupSlotEnd());
        } else if (creation.getShippingAddress() == null) {
            throw new BizException(OrderErrorCode.SHIPPING_ADDRESS_REQUIRED);
        }
        try {
            OrderCreationAmounts.check(checkout, pickup);
        } catch (ArithmeticException | IllegalArgumentException invalid) {
            throw BizException.withCause(QUOTE_INVALID, invalid);
        }
    }

    private static boolean positive(Long... values) {
        for (Long value : values) {
            if (value == null || value <= 0) {
                return false;
            }
        }
        return true;
    }
}
