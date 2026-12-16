package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.storage.ObjectStorage;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.web.CursorCodec;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.order.bo.OrderCursorBO;
import com.chainstore.order.convert.OrderQueryConvert;
import com.chainstore.order.dto.MallOrderConfirmReceiveRspDTO;
import com.chainstore.order.dto.MallOrderCursorReqDTO;
import com.chainstore.order.dto.MallOrderDetailRspDTO;
import com.chainstore.order.dto.MallOrderListItemRspDTO;
import com.chainstore.order.enums.MallOrderTab;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderAddressMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderAddress;
import com.chainstore.order.service.MallOrderActionService;
import com.chainstore.order.service.MallOrderService;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/** C 端 H5 我的订单查询、详情、确认收货与软删服务实现。 */
@Service
@RequiredArgsConstructor
public class MallOrderServiceImpl implements MallOrderService {

    private final MerchantApi merchantApi;
    private final OrderMapper orderMapper;
    private final ItemSnapshotMapper itemSnapshotMapper;
    private final OrderAddressMapper orderAddressMapper;
    private final StoreLocationApi storeLocationApi;
    private final PickupCodeApi pickupCodeApi;
    private final ShipmentApi shipmentApi;
    private final MallOrderActionService mallOrderActionService;
    private final ObjectProvider<ObjectStorage> objectStorage;

    @Override
    public CursorPageResult<MallOrderListItemRspDTO> listOrders(
            String shopCode, long customerId, MallOrderCursorReqDTO request) {
        long merchantId = merchantApi.requireOpenShop(shopCode).id();
        MallOrderCursorReqDTO effective = request == null ? new MallOrderCursorReqDTO() : request;
        MallOrderTab tab = effective.getTab() == null ? MallOrderTab.ALL : effective.getTab();
        OrderCursorBO cursor = CursorCodec.decode(effective.getCursor(), OrderCursorBO.class);
        Long cursorId = null;
        if (cursor != null) {
            if (cursor.getId() == null || cursor.getId() <= 0) {
                throw new BizException(CommonErrorCode.CURSOR_INVALID);
            }
            cursorId = cursor.getId();
        }
        int pageSize = effective.getPageSize();
        Long finalCursorId = cursorId;

        return MerchantContext.callAs(merchantId, () -> {
            List<Order> fetched = orderMapper.selectShopOrdersForMall(customerId, tab, finalCursorId, pageSize + 1);
            if (fetched.isEmpty()) {
                return new CursorPageResult<>(List.of(), null, false);
            }
            boolean hasMore = fetched.size() > pageSize;
            List<Order> page = hasMore ? fetched.subList(0, pageSize) : fetched;

            List<Long> shopIds = page.stream().map(Order::getId).toList();
            List<Order> allItems = orderMapper.selectItemsByShopIds(shopIds);
            Map<Long, List<Order>> itemsByShopId = allItems.stream()
                    .collect(Collectors.groupingBy(Order::getParentOrderId));
            Map<Long, ItemSnapshot> snapshots = loadSnapshots(allItems);
            Map<Long, LocationInfo> locations = loadLocations(page);

            List<MallOrderListItemRspDTO> dtos = page.stream()
                    .map(shop -> OrderQueryConvert.toMallListItem(
                            shop,
                            locations,
                            itemsByShopId.getOrDefault(shop.getId(), List.of()),
                            snapshots,
                            objectStorage))
                    .toList();
            String nextCursor = hasMore ? CursorCodec.encode(new OrderCursorBO(page.getLast().getId())) : null;
            return new CursorPageResult<>(dtos, nextCursor, hasMore);
        });
    }

    @Override
    public MallOrderDetailRspDTO getDetail(String shopCode, long shopOrderId, long customerId) {
        long merchantId = merchantApi.requireOpenShop(shopCode).id();
        return MerchantContext.callAs(merchantId, () -> {
            Order shop = orderMapper.selectShopOrderByIdOnly(shopOrderId);
            if (shop == null
                    || !Objects.equals(shop.getCustomerId(), customerId)
                    || !Boolean.TRUE.equals(shop.getVisible())) {
                throw new BizException(ORDER_NOT_FOUND);
            }

            List<Order> items = orderMapper.selectItemsByShopId(shop.getId(), shop.getLocationId());
            Map<Long, ItemSnapshot> snapshots = loadSnapshots(items);
            Map<Long, LocationInfo> locations = loadLocations(List.of(shop));

            OrderAddress shippingAddress = findShippingAddress(shop);
            PickupCodeDTO pickupCode = OrderFulfillmentType.PICKUP.name().equals(shop.getFulfillmentType())
                    ? pickupCodeApi.findByShopOrderId(shop.getId()).orElse(null)
                    : null;
            List<ShipmentDTO> shipments = OrderFulfillmentType.EXPRESS.name().equals(shop.getFulfillmentType())
                    ? shipmentApi.listByShopOrderId(shop.getId())
                    : List.of();
            Map<Long, Integer> shippedByItemId = OrderFulfillmentType.EXPRESS.name().equals(shop.getFulfillmentType())
                    ? shipmentApi.sumShippedQtyByShopOrderId(shop.getId())
                    : Map.of();

            return OrderQueryConvert.toMallDetail(
                    shop,
                    locations,
                    items,
                    snapshots,
                    shippedByItemId,
                    shippingAddress,
                    pickupCode,
                    shipments,
                    objectStorage);
        });
    }

    @Override
    public MallOrderConfirmReceiveRspDTO confirmReceive(String shopCode, long shopOrderId, long customerId) {
        long merchantId = merchantApi.requireOpenShop(shopCode).id();
        return MerchantContext.callAs(merchantId, () -> mallOrderActionService.confirmReceive(shopOrderId, customerId));
    }

    @Override
    public void softDelete(String shopCode, long shopOrderId, long customerId) {
        long merchantId = merchantApi.requireOpenShop(shopCode).id();
        MerchantContext.runAs(merchantId, () -> mallOrderActionService.softDelete(shopOrderId, customerId));
    }

    private OrderAddress findShippingAddress(Order shop) {
        if (!OrderFulfillmentType.EXPRESS.name().equals(shop.getFulfillmentType())) {
            return null;
        }
        return orderAddressMapper.selectShopAddresses(shop.getId(), shop.getLocationId()).stream()
                .filter(addr -> "SHIP_TO".equals(addr.getAddressType()))
                .findFirst()
                .orElse(null);
    }

    private Map<Long, ItemSnapshot> loadSnapshots(List<Order> items) {
        Set<Long> snapshotIds = items.stream()
                .map(Order::getSnapshotId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (snapshotIds.isEmpty()) {
            return Map.of();
        }
        return itemSnapshotMapper.selectSnapshotsByIds(snapshotIds).stream()
                .collect(Collectors.toMap(ItemSnapshot::getId, Function.identity(), (a, b) -> a));
    }

    private Map<Long, LocationInfo> loadLocations(List<Order> shops) {
        Set<Long> locIds = new HashSet<>();
        for (Order shop : shops) {
            if (shop.getLocationId() != null) {
                locIds.add(shop.getLocationId());
            }
            if (shop.getPickupLocationId() != null) {
                locIds.add(shop.getPickupLocationId());
            }
        }
        if (locIds.isEmpty()) {
            return Map.of();
        }
        return storeLocationApi.findByIds(locIds).stream()
                .collect(Collectors.toMap(LocationInfo::getId, Function.identity(), (a, b) -> a));
    }
}
