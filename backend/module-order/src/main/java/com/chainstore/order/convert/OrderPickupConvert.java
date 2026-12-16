package com.chainstore.order.convert;

import com.chainstore.auth.api.dto.CustomerBriefDTO;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.dto.PickupOrderItemRspDTO;
import com.chainstore.order.dto.PickupPreviewRspDTO;
import com.chainstore.order.dto.PickupRecordRspDTO;
import com.chainstore.order.dto.PickupVerifyRspDTO;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** 自提核销 DTO 与操作日志转换。 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class OrderPickupConvert {

    public static final String RECEIVE_TYPE_PICKUP_VERIFY = "PICKUP_VERIFY";

    public static PickupPreviewRspDTO toPreview(
            PickupCodeDTO pickupCode,
            Order shop,
            String locationName,
            CustomerBriefDTO customer,
            List<Order> items,
            Map<Long, ItemSnapshot> snapshots,
            boolean outsidePickupSlot,
            String outsidePickupSlotTip) {
        List<PickupOrderItemRspDTO> itemDtos = items.stream()
                .map(item -> toOrderItem(item, snapshots.get(item.getSnapshotId())))
                .toList();
        return PickupPreviewRspDTO.builder()
                .pickupCodeId(pickupCode.getId())
                .code(pickupCode.getCode())
                .pickupCodeStatus(pickupCode.getStatus() == null ? null : pickupCode.getStatus().name())
                .shopOrderId(shop.getId())
                .shopOrderNo(shop.getOrderNo())
                .orderStatus(shop.getStatus())
                .pickupLocationId(pickupCode.getLocationId())
                .pickupLocationName(locationName)
                .pickupDate(shop.getPickupDate())
                .pickupSlotStart(shop.getPickupSlotStart())
                .pickupSlotEnd(shop.getPickupSlotEnd())
                .outsidePickupSlot(outsidePickupSlot)
                .outsidePickupSlotTip(outsidePickupSlotTip)
                .customerNickname(customer == null ? null : customer.getNickname())
                .customerMaskedPhone(customer == null ? null : customer.getMaskedPhone())
                .goodsAmount(shop.getGoodsAmount())
                .promotionAmount(shop.getPromotionAmount())
                .pointsAmount(shop.getPointsAmount())
                .payAmount(shop.getPayAmount())
                .buyerRemark(shop.getBuyerRemark())
                .verifiedAt(pickupCode.getVerifiedAt())
                .verifiedBy(pickupCode.getVerifiedBy())
                .items(itemDtos)
                .build();
    }

    public static PickupVerifyRspDTO toVerifyRsp(
            PickupCodeDTO verified,
            Order shop,
            String locationName,
            boolean outsidePickupSlot,
            String outsidePickupSlotTip) {
        return PickupVerifyRspDTO.builder()
                .shopOrderId(shop.getId())
                .shopOrderNo(shop.getOrderNo())
                .code(verified.getCode())
                .orderStatus(shop.getStatus())
                .pickupLocationId(verified.getLocationId())
                .pickupLocationName(locationName)
                .verifiedAt(verified.getVerifiedAt())
                .verifiedBy(verified.getVerifiedBy())
                .outsidePickupSlot(outsidePickupSlot)
                .outsidePickupSlotTip(outsidePickupSlotTip)
                .build();
    }

    public static PickupRecordRspDTO toRecord(
            PickupCodeDTO record,
            Order shop,
            String locationName,
            CustomerBriefDTO customer,
            List<Order> items,
            Map<Long, ItemSnapshot> snapshots) {
        return PickupRecordRspDTO.builder()
                .pickupCodeId(record.getId())
                .code(record.getCode())
                .shopOrderId(record.getShopOrderId())
                .shopOrderNo(shop == null ? null : shop.getOrderNo())
                .pickupLocationId(record.getLocationId())
                .pickupLocationName(locationName)
                .customerNickname(customer == null ? null : customer.getNickname())
                .customerMaskedPhone(customer == null ? null : customer.getMaskedPhone())
                .itemSummary(buildItemSummary(items, snapshots))
                .totalQuantity(shop == null ? 0 : shop.getQuantity())
                .payAmount(shop == null ? 0L : shop.getPayAmount())
                .verifiedAt(record.getVerifiedAt())
                .verifiedBy(record.getVerifiedBy())
                .build();
    }

    public static OrderOperateLog markReceived(
            Order order,
            long logId,
            LocalDateTime now,
            LocalDateTime expiredAt,
            long staffId,
            boolean outsidePickupSlot) {
        OrderStatus fromStatus = order.getStatus();
        order.setStatus(OrderStatus.RECEIVED);
        order.setStatusEx(null);
        order.setReceiveTime(now);
        order.setReceiveType(RECEIVE_TYPE_PICKUP_VERIFY);
        order.setExpiredAt(expiredAt);
        order.setUpdatedAt(now);
        order.setUpdatedBy(staffId);

        OrderOperateLog log = new OrderOperateLog();
        log.setId(logId);
        log.setOrderId(order.getId());
        log.setLevel(order.getLevel());
        log.setOperateType("PICKUP_VERIFY");
        log.setOperatorType("STAFF");
        log.setOperatorId(staffId);
        log.setFromContent("{\"status\":\"" + fromStatus.name() + "\"}");
        log.setToContent("{\"status\":\"RECEIVED\",\"receiveType\":\"PICKUP_VERIFY\"}");
        log.setRemark(outsidePickupSlot ? "outsidePickupSlot=true" : null);
        log.setCreatedAt(now);
        log.setCreatedBy(staffId);
        return log;
    }

    private static PickupOrderItemRspDTO toOrderItem(Order item, ItemSnapshot snapshot) {
        return PickupOrderItemRspDTO.builder()
                .itemOrderId(item.getId())
                .productId(item.getProductId())
                .skuId(item.getSkuId())
                .title(snapshot == null ? null : snapshot.getTitle())
                .imageKey(snapshot == null ? null : snapshot.getImageKey())
                .specText(snapshot == null ? null : snapshot.getSpecText())
                .quantity(item.getQuantity())
                .unitPrice(snapshot == null ? null : snapshot.getPrice())
                .payAmount(item.getPayAmount())
                .build();
    }

    private static String buildItemSummary(List<Order> items, Map<Long, ItemSnapshot> snapshots) {
        if (items == null || items.isEmpty()) {
            return "";
        }
        Order first = items.getFirst();
        ItemSnapshot firstSnap = snapshots.get(first.getSnapshotId());
        String firstTitle = firstSnap == null || firstSnap.getTitle() == null ? "商品" : firstSnap.getTitle();
        int totalQty = items.stream().mapToInt(item -> item.getQuantity() == null ? 0 : item.getQuantity()).sum();
        if (items.size() == 1) {
            return firstTitle + " ×" + totalQty;
        }
        return firstTitle + " 等" + totalQty + "件";
    }
}
