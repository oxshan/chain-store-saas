package com.chainstore.order.convert;

import com.chainstore.auth.api.dto.CustomerAddressSnapshotDTO;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.OrderCreationBO;
import com.chainstore.order.bo.OrderReservationBO;
import com.chainstore.order.dto.OrderCreateReqDTO;
import com.chainstore.order.dto.OrderCreateRspDTO;
import com.chainstore.order.dto.OrderPreviewReqDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderAddress;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.impl.PricingAmounts;
import com.chainstore.store.api.dto.PickupSlot;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class OrderCreationConvert {

    public static OrderPreviewReqDTO checkout(OrderCreateReqDTO request, CustomerAddressSnapshotDTO address) {
        OrderPreviewReqDTO checkout = new OrderPreviewReqDTO();
        checkout.setStoreId(request.getStoreId());
        checkout.setFulfillmentType(request.getFulfillmentType());
        checkout.setProvinceCode(address == null ? null : address.getProvinceCode());
        checkout.setCartItemIds(request.getCartItemIds());
        checkout.setItems(request.getItems());
        checkout.setMemberCouponId(request.getMemberCouponId());
        checkout.setRequestedPoints(request.getRequestedPoints());
        return checkout;
    }

    public static OrderReservationBO reservation(OrderCreationBO creation, PickupSlot slot) {
        return OrderReservationBO.builder()
                .checkout(creation.getCheckout()).customerId(creation.getCustomerId()).memberId(creation.getMemberId())
                .shopOrderId(creation.getShopOrderId()).shopOrderNo(creation.getShopOrderNo())
                .storeId(creation.getStoreId()).fulfillmentType(creation.getFulfillmentType()).pickupSlot(slot).build();
    }

    public static OrderCreateRspDTO response(OrderCreationBO creation, OrderStatus status) {
        return OrderCreateRspDTO.builder()
                .payOrderId(creation.getPayOrderId()).payOrderNo(creation.getPayOrderNo())
                .shopOrderId(creation.getShopOrderId()).shopOrderNo(creation.getShopOrderNo())
                .payAmount(creation.getCheckout().getQuote().getTotals().payAmount())
                .status(status).expiredAt(status == OrderStatus.CREATED ? creation.getExpiredAt() : null).build();
    }

    public static Order pay(OrderCreationBO creation) {
        Order pay = summary(creation, OrderLevel.PAY, creation.getPayOrderId(), creation.getPayOrderNo());
        pay.setPlatformType("H5");
        return pay;
    }

    public static Order shop(OrderCreationBO creation) {
        Order shop = summary(creation, OrderLevel.SHOP, creation.getShopOrderId(), creation.getShopOrderNo());
        shop.setParentOrderId(creation.getPayOrderId());
        shop.setBuyerRemark(creation.getBuyerRemark());
        shop.setPromotionDetail(creation.getCheckout().getQuote().getPromotionDetail());
        if (creation.getFulfillmentType() == OrderFulfillmentType.PICKUP) {
            shop.setPickupLocationId(creation.getStoreId());
            shop.setPickupDate(creation.getPickupDate());
            shop.setPickupSlotStart(creation.getPickupSlotStart());
            shop.setPickupSlotEnd(creation.getPickupSlotEnd());
        } else {
            shop.setExpectedShipDate(creation.getCheckout().getExpectedShipDate());
        }
        return shop;
    }

    private static Order summary(OrderCreationBO creation, OrderLevel level, long id, String number) {
        var totals = creation.getCheckout().getQuote().getTotals();
        Order order = order(creation, level, id, number, totals);
        order.setFreightAmount(totals.freightAmount());
        order.setExpiredAt(creation.getExpiredAt());
        return order;
    }

    public static Order item(OrderCreationBO creation, int index, long id, String number, long snapshotId) {
        var checkout = creation.getCheckout();
        var sku = checkout.getItems().get(index).getSku();
        Order item = order(creation, OrderLevel.ITEM, id, number, checkout.getQuote().getItems().get(index));
        item.setParentOrderId(creation.getShopOrderId());
        item.setProductId(sku.getProductId());
        item.setSkuId(sku.getSkuId());
        item.setHqProductId(sku.getHqProductId());
        item.setHqSkuId(sku.getHqSkuId());
        item.setSnapshotId(snapshotId);
        return item;
    }

    private static Order order(OrderCreationBO creation, OrderLevel level, long id, String number,
            PricingAmounts amounts) {
        Order order = new Order();
        order.setId(id);
        order.setOrderNo(number);
        order.setLevel(level);
        order.setCustomerId(creation.getCustomerId());
        order.setMemberId(creation.getMemberId());
        order.setStatus(OrderStatus.CREATED);
        order.setCreatedAt(creation.getCreatedAt());
        order.setCreatedBy(creation.getCustomerId());
        order.setQuantity(amounts.quantity());
        order.setGoodsAmount(amounts.goodsAmount());
        order.setPromotionAmount(amounts.promotionAmount());
        order.setPointsUsed(amounts.pointsUsed());
        order.setPointsAmount(amounts.pointsAmount());
        order.setPayAmount(amounts.payAmount());
        if (level != OrderLevel.PAY) {
            order.setPayOrderId(creation.getPayOrderId());
            order.setLocationId(creation.getCheckout().getStockLocationId());
            order.setFulfillmentType(creation.getFulfillmentType().name());
        }
        return order;
    }

    public static OrderAddress address(OrderCreationBO creation, long id) {
        var snapshot = creation.getShippingAddress();
        OrderAddress address = new OrderAddress();
        address.setId(id);
        address.setOrderId(creation.getShopOrderId());
        address.setAddressType("SHIP_TO");
        address.setName(snapshot.getName());
        address.setPhone(snapshot.getPhone());
        address.setProvinceCode(snapshot.getProvinceCode());
        address.setCityCode(snapshot.getCityCode());
        address.setDistrictCode(snapshot.getDistrictCode());
        address.setProvince(snapshot.getProvince());
        address.setCity(snapshot.getCity());
        address.setDistrict(snapshot.getDistrict());
        address.setDetail(snapshot.getDetail());
        address.setCreatedAt(creation.getCreatedAt());
        address.setCreatedBy(creation.getCustomerId());
        return address;
    }

    public static OrderOperateLog created(Order order, long id) {
        OrderOperateLog log = new OrderOperateLog();
        log.setId(id);
        log.setOrderId(order.getId());
        log.setLevel(order.getLevel());
        log.setOperateType("STATUS_CHANGE");
        log.setOperatorType("CUSTOMER");
        log.setOperatorId(order.getCustomerId());
        log.setToContent("{\"status\":\"CREATED\"}");
        log.setCreatedAt(order.getCreatedAt());
        log.setCreatedBy(order.getCustomerId());
        return log;
    }
}
