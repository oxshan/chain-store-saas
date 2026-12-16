package com.chainstore.order.convert;

import com.chainstore.auth.api.dto.CustomerBriefDTO;
import com.chainstore.common.storage.ObjectStorage;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemDTO;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.dto.MallOrderConfirmReceiveRspDTO;
import com.chainstore.order.dto.MallOrderDetailRspDTO;
import com.chainstore.order.dto.MallOrderListItemRspDTO;
import com.chainstore.order.dto.MallOrderPickupCodeRspDTO;
import com.chainstore.order.dto.MerchantOrderDetailRspDTO;
import com.chainstore.order.dto.MerchantOrderListItemRspDTO;
import com.chainstore.order.dto.OrderAddressRspDTO;
import com.chainstore.order.dto.OrderFullReductionHitRspDTO;
import com.chainstore.order.dto.OrderItemSummaryRspDTO;
import com.chainstore.order.dto.OrderOperateLogRspDTO;
import com.chainstore.order.dto.OrderPickupSummaryRspDTO;
import com.chainstore.order.dto.OrderPromotionSummaryRspDTO;
import com.chainstore.order.dto.OrderShipmentDetailRspDTO;
import com.chainstore.order.dto.OrderShipmentItemRspDTO;
import com.chainstore.order.dto.SellerRemarkRspDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderAddress;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.store.api.dto.LocationInfo;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** 双端订单列表、详情、备注、确认收货与软删转换器。 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class OrderQueryConvert {

    public static final String RECEIVE_TYPE_BUYER = "BUYER";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static boolean isPickupOverdue(Order shop, LocalDateTime now) {
        if (shop == null || now == null) {
            return false;
        }
        if (!OrderFulfillmentType.PICKUP.name().equals(shop.getFulfillmentType())
                || shop.getStatus() != OrderStatus.PAID
                || shop.getPickupDate() == null
                || shop.getPickupSlotEnd() == null) {
            return false;
        }
        return now.isAfter(LocalDateTime.of(shop.getPickupDate(), shop.getPickupSlotEnd()));
    }

    public static MerchantOrderListItemRspDTO toMerchantListItem(
            Order shop,
            Map<Long, LocationInfo> locations,
            CustomerBriefDTO customer,
            List<Order> items,
            Map<Long, ItemSnapshot> snapshots,
            Map<Long, Integer> shippedByItemId,
            LocalDateTime now,
            ObjectProvider<ObjectStorage> storage) {
        LocationInfo location = shop.getLocationId() == null ? null : locations.get(shop.getLocationId());
        LocationInfo pickupLocation = shop.getPickupLocationId() == null
                ? null
                : locations.get(shop.getPickupLocationId());
        return MerchantOrderListItemRspDTO.builder()
                .shopOrderId(shop.getId())
                .payOrderId(shop.getPayOrderId())
                .orderNo(shop.getOrderNo())
                .status(shop.getStatus())
                .statusEx(shop.getStatusEx())
                .fulfillmentType(shop.getFulfillmentType())
                .locationId(shop.getLocationId())
                .locationName(location == null ? null : location.getName())
                .pickupLocationId(shop.getPickupLocationId())
                .pickupLocationName(pickupLocation == null ? null : pickupLocation.getName())
                .customerId(shop.getCustomerId())
                .customerNickname(customer == null ? null : customer.getNickname())
                .customerMaskedPhone(customer == null ? null : customer.getMaskedPhone())
                .quantity(shop.getQuantity())
                .goodsAmount(shop.getGoodsAmount())
                .promotionAmount(shop.getPromotionAmount())
                .pointsUsed(shop.getPointsUsed())
                .pointsAmount(shop.getPointsAmount())
                .freightAmount(shop.getFreightAmount())
                .payAmount(shop.getPayAmount())
                .pickupDate(shop.getPickupDate())
                .pickupSlotStart(shop.getPickupSlotStart())
                .pickupSlotEnd(shop.getPickupSlotEnd())
                .pickupOverdue(isPickupOverdue(shop, now))
                .buyerRemark(shop.getBuyerRemark())
                .sellerRemark(shop.getSellerRemark())
                .createdAt(shop.getCreatedAt())
                .payTime(shop.getPayTime())
                .shipTime(shop.getShipTime())
                .receiveTime(shop.getReceiveTime())
                .completeTime(shop.getCompleteTime())
                .cancelTime(shop.getCancelTime())
                .expiredAt(shop.getExpiredAt())
                .items(toItemSummaries(items, snapshots, shippedByItemId, storage))
                .build();
    }

    public static MerchantOrderDetailRspDTO toMerchantDetail(
            Order shop,
            Map<Long, LocationInfo> locations,
            CustomerBriefDTO customer,
            List<Order> items,
            Map<Long, ItemSnapshot> snapshots,
            Map<Long, Integer> shippedByItemId,
            OrderAddress shippingAddress,
            PickupCodeDTO pickupCode,
            List<ShipmentDTO> shipments,
            List<OrderOperateLog> operateLogs,
            LocalDateTime now,
            ObjectProvider<ObjectStorage> storage) {
        LocationInfo location = shop.getLocationId() == null ? null : locations.get(shop.getLocationId());
        LocationInfo pickupLocation = shop.getPickupLocationId() == null
                ? null
                : locations.get(shop.getPickupLocationId());
        return MerchantOrderDetailRspDTO.builder()
                .shopOrderId(shop.getId())
                .payOrderId(shop.getPayOrderId())
                .orderNo(shop.getOrderNo())
                .status(shop.getStatus())
                .statusEx(shop.getStatusEx())
                .reverseStatus(shop.getReverseStatus())
                .fulfillmentType(shop.getFulfillmentType())
                .locationId(shop.getLocationId())
                .locationName(location == null ? null : location.getName())
                .pickupLocationId(shop.getPickupLocationId())
                .pickupLocationName(pickupLocation == null ? null : pickupLocation.getName())
                .pickupLocationAddress(pickupLocation == null ? null : pickupLocation.getAddress())
                .pickupLocationPhone(pickupLocation == null ? null : pickupLocation.getPhone())
                .customerId(shop.getCustomerId())
                .customerNickname(customer == null ? null : customer.getNickname())
                .customerMaskedPhone(customer == null ? null : customer.getMaskedPhone())
                .quantity(shop.getQuantity())
                .goodsAmount(shop.getGoodsAmount())
                .promotionAmount(shop.getPromotionAmount())
                .pointsUsed(shop.getPointsUsed())
                .pointsAmount(shop.getPointsAmount())
                .freightAmount(shop.getFreightAmount())
                .payAmount(shop.getPayAmount())
                .promotionSummary(parsePromotionSummary(shop))
                .pickupDate(shop.getPickupDate())
                .pickupSlotStart(shop.getPickupSlotStart())
                .pickupSlotEnd(shop.getPickupSlotEnd())
                .pickupOverdue(isPickupOverdue(shop, now))
                .expectedShipDate(shop.getExpectedShipDate())
                .buyerRemark(shop.getBuyerRemark())
                .sellerRemark(shop.getSellerRemark())
                .receiveType(shop.getReceiveType())
                .cancelReason(shop.getCancelReason())
                .createdAt(shop.getCreatedAt())
                .payTime(shop.getPayTime())
                .shipTime(shop.getShipTime())
                .receiveTime(shop.getReceiveTime())
                .completeTime(shop.getCompleteTime())
                .cancelTime(shop.getCancelTime())
                .expiredAt(shop.getExpiredAt())
                .shippingAddress(toAddressRsp(shippingAddress))
                .pickupCode(toMerchantPickupSummary(pickupCode))
                .items(toItemSummaries(items, snapshots, shippedByItemId, storage))
                .shipments(toShipmentDetails(shipments))
                .operateLogs(toOperateLogs(operateLogs))
                .build();
    }

    public static MallOrderListItemRspDTO toMallListItem(
            Order shop,
            Map<Long, LocationInfo> locations,
            List<Order> items,
            Map<Long, ItemSnapshot> snapshots,
            ObjectProvider<ObjectStorage> storage) {
        LocationInfo location = shop.getLocationId() == null ? null : locations.get(shop.getLocationId());
        LocationInfo pickupLocation = shop.getPickupLocationId() == null
                ? null
                : locations.get(shop.getPickupLocationId());
        return MallOrderListItemRspDTO.builder()
                .shopOrderId(shop.getId())
                .payOrderId(shop.getPayOrderId())
                .orderNo(shop.getOrderNo())
                .status(shop.getStatus())
                .statusEx(shop.getStatusEx())
                .fulfillmentType(shop.getFulfillmentType())
                .locationId(shop.getLocationId())
                .locationName(location == null ? null : location.getName())
                .pickupLocationId(shop.getPickupLocationId())
                .pickupLocationName(pickupLocation == null ? null : pickupLocation.getName())
                .quantity(shop.getQuantity())
                .goodsAmount(shop.getGoodsAmount())
                .promotionAmount(shop.getPromotionAmount())
                .pointsAmount(shop.getPointsAmount())
                .freightAmount(shop.getFreightAmount())
                .payAmount(shop.getPayAmount())
                .pickupDate(shop.getPickupDate())
                .pickupSlotStart(shop.getPickupSlotStart())
                .pickupSlotEnd(shop.getPickupSlotEnd())
                .createdAt(shop.getCreatedAt())
                .expiredAt(shop.getExpiredAt())
                .items(toItemSummaries(items, snapshots, Map.of(), storage))
                .build();
    }

    public static MallOrderDetailRspDTO toMallDetail(
            Order shop,
            Map<Long, LocationInfo> locations,
            List<Order> items,
            Map<Long, ItemSnapshot> snapshots,
            Map<Long, Integer> shippedByItemId,
            OrderAddress shippingAddress,
            PickupCodeDTO pickupCode,
            List<ShipmentDTO> shipments,
            ObjectProvider<ObjectStorage> storage) {
        LocationInfo location = shop.getLocationId() == null ? null : locations.get(shop.getLocationId());
        LocationInfo pickupLocation = shop.getPickupLocationId() == null
                ? null
                : locations.get(shop.getPickupLocationId());
        return MallOrderDetailRspDTO.builder()
                .shopOrderId(shop.getId())
                .payOrderId(shop.getPayOrderId())
                .orderNo(shop.getOrderNo())
                .status(shop.getStatus())
                .statusEx(shop.getStatusEx())
                .reverseStatus(shop.getReverseStatus())
                .fulfillmentType(shop.getFulfillmentType())
                .locationId(shop.getLocationId())
                .locationName(location == null ? null : location.getName())
                .pickupLocationId(shop.getPickupLocationId())
                .pickupLocationName(pickupLocation == null ? null : pickupLocation.getName())
                .pickupLocationAddress(pickupLocation == null ? null : pickupLocation.getAddress())
                .pickupLocationPhone(pickupLocation == null ? null : pickupLocation.getPhone())
                .quantity(shop.getQuantity())
                .goodsAmount(shop.getGoodsAmount())
                .promotionAmount(shop.getPromotionAmount())
                .pointsUsed(shop.getPointsUsed())
                .pointsAmount(shop.getPointsAmount())
                .freightAmount(shop.getFreightAmount())
                .payAmount(shop.getPayAmount())
                .promotionSummary(parsePromotionSummary(shop))
                .pickupDate(shop.getPickupDate())
                .pickupSlotStart(shop.getPickupSlotStart())
                .pickupSlotEnd(shop.getPickupSlotEnd())
                .expectedShipDate(shop.getExpectedShipDate())
                .buyerRemark(shop.getBuyerRemark())
                .receiveType(shop.getReceiveType())
                .cancelReason(shop.getCancelReason())
                .createdAt(shop.getCreatedAt())
                .payTime(shop.getPayTime())
                .shipTime(shop.getShipTime())
                .receiveTime(shop.getReceiveTime())
                .completeTime(shop.getCompleteTime())
                .cancelTime(shop.getCancelTime())
                .expiredAt(shop.getExpiredAt())
                .shippingAddress(toAddressRsp(shippingAddress))
                .pickupCode(toMallPickupCode(pickupCode))
                .items(toItemSummaries(items, snapshots, shippedByItemId, storage))
                .shipments(toShipmentDetails(shipments))
                .build();
    }

    public static SellerRemarkRspDTO toSellerRemarkRsp(Order shop) {
        return SellerRemarkRspDTO.builder()
                .shopOrderId(shop.getId())
                .sellerRemark(shop.getSellerRemark())
                .updatedAt(shop.getUpdatedAt())
                .build();
    }

    public static MallOrderConfirmReceiveRspDTO toConfirmReceiveRsp(Order shop) {
        return MallOrderConfirmReceiveRspDTO.builder()
                .shopOrderId(shop.getId())
                .orderNo(shop.getOrderNo())
                .status(shop.getStatus())
                .receiveType(shop.getReceiveType())
                .receiveTime(shop.getReceiveTime())
                .expiredAt(shop.getExpiredAt())
                .build();
    }

    public static OrderOperateLog buildSellerRemarkLog(
            Order shop,
            long logId,
            String oldRemark,
            String newRemark,
            LocalDateTime now,
            long staffId) {
        ObjectNode fromNode = JSON.createObjectNode();
        if (oldRemark == null) {
            fromNode.putNull("sellerRemark");
        } else {
            fromNode.put("sellerRemark", oldRemark);
        }
        ObjectNode toNode = JSON.createObjectNode();
        if (newRemark == null) {
            toNode.putNull("sellerRemark");
        } else {
            toNode.put("sellerRemark", newRemark);
        }
        OrderOperateLog log = new OrderOperateLog();
        log.setId(logId);
        log.setOrderId(shop.getId());
        log.setLevel(shop.getLevel());
        log.setOperateType("SELLER_REMARK");
        log.setOperatorType("STAFF");
        log.setOperatorId(staffId);
        log.setFromContent(JSON.writeValueAsString(fromNode));
        log.setToContent(JSON.writeValueAsString(toNode));
        log.setRemark(newRemark);
        log.setCreatedAt(now);
        log.setCreatedBy(staffId);
        return log;
    }

    public static OrderOperateLog markBuyerReceived(
            Order order,
            long logId,
            LocalDateTime now,
            LocalDateTime expiredAt,
            long customerId) {
        OrderStatus fromStatus = order.getStatus();
        order.setStatus(OrderStatus.RECEIVED);
        order.setStatusEx(null);
        order.setReceiveTime(now);
        order.setReceiveType(RECEIVE_TYPE_BUYER);
        order.setExpiredAt(expiredAt);
        order.setUpdatedAt(now);
        order.setUpdatedBy(customerId);

        OrderOperateLog log = new OrderOperateLog();
        log.setId(logId);
        log.setOrderId(order.getId());
        log.setLevel(order.getLevel());
        log.setOperateType("CONFIRM_RECEIVE");
        log.setOperatorType("CUSTOMER");
        log.setOperatorId(customerId);
        log.setFromContent("{\"status\":\"" + fromStatus.name() + "\"}");
        log.setToContent("{\"status\":\"RECEIVED\",\"receiveType\":\"BUYER\"}");
        log.setRemark(null);
        log.setCreatedAt(now);
        log.setCreatedBy(customerId);
        return log;
    }

    public static OrderOperateLog buildBuyerDeleteLog(
            Order shop,
            long logId,
            LocalDateTime now,
            long customerId) {
        OrderOperateLog log = new OrderOperateLog();
        log.setId(logId);
        log.setOrderId(shop.getId());
        log.setLevel(shop.getLevel());
        log.setOperateType("BUYER_DELETE");
        log.setOperatorType("CUSTOMER");
        log.setOperatorId(customerId);
        log.setFromContent("{\"visible\":true}");
        log.setToContent("{\"visible\":false}");
        log.setRemark(null);
        log.setCreatedAt(now);
        log.setCreatedBy(customerId);
        return log;
    }

    public static String maskPickupCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        if (code.length() < 8) {
            return "****";
        }
        return code.substring(0, 4) + "****" + code.substring(code.length() - 4);
    }

    private static List<OrderItemSummaryRspDTO> toItemSummaries(
            List<Order> items,
            Map<Long, ItemSnapshot> snapshots,
            Map<Long, Integer> shippedByItemId,
            ObjectProvider<ObjectStorage> storage) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        return items.stream()
                .map(item -> {
                    ItemSnapshot snap = snapshots.get(item.getSnapshotId());
                    int qty = item.getQuantity() == null ? 0 : item.getQuantity();
                    int shipped = shippedByItemId == null ? 0 : shippedByItemId.getOrDefault(item.getId(), 0);
                    int remaining = Math.max(0, qty - shipped);
                    String imageKey = snap == null ? null : snap.getImageKey();
                    return OrderItemSummaryRspDTO.builder()
                            .itemOrderId(item.getId())
                            .productId(item.getProductId())
                            .skuId(item.getSkuId())
                            .title(snap == null ? null : snap.getTitle())
                            .imageKey(imageKey)
                            .imageUrl(storage == null ? null : OrderImageConvert.imageUrl(imageKey, storage))
                            .specText(snap == null ? null : snap.getSpecText())
                            .quantity(qty)
                            .shippedQty(shipped)
                            .remainingShipQty(remaining)
                            .unitPrice(snap == null ? null : snap.getPrice())
                            .originalPrice(snap == null ? null : snap.getOriginalPrice())
                            .goodsAmount(item.getGoodsAmount())
                            .promotionAmount(item.getPromotionAmount())
                            .pointsAmount(item.getPointsAmount())
                            .payAmount(item.getPayAmount())
                            .status(item.getStatus())
                            .statusEx(item.getStatusEx())
                            .build();
                })
                .toList();
    }

    private static OrderAddressRspDTO toAddressRsp(OrderAddress address) {
        if (address == null) {
            return null;
        }
        return OrderAddressRspDTO.builder()
                .name(address.getName())
                .phone(address.getPhone())
                .province(address.getProvince())
                .city(address.getCity())
                .district(address.getDistrict())
                .street(address.getStreet())
                .detail(address.getDetail())
                .build();
    }

    private static OrderPickupSummaryRspDTO toMerchantPickupSummary(PickupCodeDTO dto) {
        if (dto == null) {
            return null;
        }
        return OrderPickupSummaryRspDTO.builder()
                .pickupCodeId(dto.getId())
                .maskedCode(maskPickupCode(dto.getCode()))
                .status(dto.getStatus() == null ? null : dto.getStatus().name())
                .verifiedBy(dto.getVerifiedBy())
                .verifiedAt(dto.getVerifiedAt())
                .build();
    }

    private static MallOrderPickupCodeRspDTO toMallPickupCode(PickupCodeDTO dto) {
        if (dto == null) {
            return null;
        }
        return MallOrderPickupCodeRspDTO.builder()
                .code(dto.getCode())
                .qrPayload(dto.getCode())
                .status(dto.getStatus() == null ? null : dto.getStatus().name())
                .verifiedAt(dto.getVerifiedAt())
                .build();
    }

    private static List<OrderShipmentDetailRspDTO> toShipmentDetails(List<ShipmentDTO> shipments) {
        if (shipments == null || shipments.isEmpty()) {
            return List.of();
        }
        return shipments.stream()
                .map(s -> OrderShipmentDetailRspDTO.builder()
                        .shipmentId(s.getId())
                        .packageSeq(s.getPackageSeq())
                        .companyCode(s.getCompanyCode())
                        .companyName(s.getCompanyName())
                        .waybillNo(s.getWaybillNo())
                        .shippedBy(s.getShippedBy())
                        .shippedAt(s.getShippedAt())
                        .trackState(s.getTrackState())
                        .trackStateName(s.getTrackStateName())
                        .lastTrackAt(s.getLastTrackAt())
                        .signedAt(s.getSignedAt())
                        .items(toShipmentItems(s.getItems()))
                        .build())
                .toList();
    }

    private static List<OrderShipmentItemRspDTO> toShipmentItems(List<ShipmentItemDTO> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        return items.stream()
                .map(i -> OrderShipmentItemRspDTO.builder()
                        .id(i.getId())
                        .itemOrderId(i.getItemOrderId())
                        .quantity(i.getQuantity())
                        .build())
                .toList();
    }

    private static List<OrderOperateLogRspDTO> toOperateLogs(List<OrderOperateLog> logs) {
        if (logs == null || logs.isEmpty()) {
            return List.of();
        }
        return logs.stream()
                .map(log -> OrderOperateLogRspDTO.builder()
                        .id(log.getId())
                        .operateType(log.getOperateType())
                        .operatorType(log.getOperatorType())
                        .operatorId(log.getOperatorId())
                        .fromContent(log.getFromContent())
                        .toContent(log.getToContent())
                        .remark(log.getRemark())
                        .createdAt(log.getCreatedAt())
                        .build())
                .toList();
    }

    private static OrderPromotionSummaryRspDTO parsePromotionSummary(Order shop) {
        long fullReductionAmount = 0L;
        long couponAmount = 0L;
        Long memberCouponId = null;
        List<OrderFullReductionHitRspDTO> hits = new ArrayList<>();

        String raw = shop.getPromotionDetail();
        if (raw != null && !raw.isBlank()) {
            try {
                JsonNode root = JSON.readTree(raw);
                if (root != null && root.isObject()) {
                    fullReductionAmount = root.path("fullReductionAmount").asLong(0L);
                    couponAmount = root.path("couponAmount").asLong(0L);
                    JsonNode couponIdNode = root.get("memberCouponId");
                    if (couponIdNode != null && !couponIdNode.isNull()) {
                        String text = couponIdNode.asString();
                        if (text != null && !text.isBlank()) {
                            memberCouponId = Long.parseLong(text);
                        }
                    }
                    JsonNode reductions = root.get("fullReductions");
                    if (reductions != null && reductions.isArray()) {
                        for (JsonNode hitNode : reductions) {
                            String actIdText = hitNode.path("activityId").asString(null);
                            Long actId = (actIdText == null || actIdText.isBlank()) ? null : Long.parseLong(actIdText);
                            long disc = hitNode.path("discountAmount").asLong(0L);
                            hits.add(OrderFullReductionHitRspDTO.builder()
                                    .activityId(actId)
                                    .discountAmount(disc)
                                    .build());
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // 兼容历史或空快照，避免解析失败阻断详情查询
            }
        }
        return OrderPromotionSummaryRspDTO.builder()
                .fullReductionAmount(fullReductionAmount)
                .couponAmount(couponAmount)
                .memberCouponId(memberCouponId)
                .pointsUsed(shop.getPointsUsed() == null ? 0 : shop.getPointsUsed())
                .pointsAmount(shop.getPointsAmount() == null ? 0L : shop.getPointsAmount())
                .fullReductions(List.copyOf(hits))
                .build();
    }
}
