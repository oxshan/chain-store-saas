package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.auth.api.CustomerApi;
import com.chainstore.auth.api.dto.CustomerBriefDTO;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.json.ApiDateTime;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.storage.ObjectStorage;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.MerchantOrderQueryBO;
import com.chainstore.order.convert.OrderQueryConvert;
import com.chainstore.order.dto.MerchantOrderDetailRspDTO;
import com.chainstore.order.dto.MerchantOrderListItemRspDTO;
import com.chainstore.order.dto.MerchantOrderPageReqDTO;
import com.chainstore.order.dto.SellerRemarkRspDTO;
import com.chainstore.order.dto.SellerRemarkUpdateReqDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderAddressMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderAddress;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.MerchantOrderService;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 商户后台店铺级订单查询与卖家备注服务实现。 */
@Service
@RequiredArgsConstructor
public class MerchantOrderServiceImpl implements MerchantOrderService {

    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "createdAt", "ord.created_at",
            "payAmount", "ord.pay_amount",
            "id", "ord.id");

    private final OrderMapper orderMapper;
    private final ItemSnapshotMapper itemSnapshotMapper;
    private final OrderAddressMapper orderAddressMapper;
    private final OrderOperateLogMapper orderOperateLogMapper;
    private final StoreLocationApi storeLocationApi;
    private final CustomerApi customerApi;
    private final PickupCodeApi pickupCodeApi;
    private final ShipmentApi shipmentApi;
    private final ObjectProvider<ObjectStorage> objectStorage;
    private final SnowflakeIdGenerator idGenerator;
    private final Clock clock;

    @Override
    public PageResult<MerchantOrderListItemRspDTO> pageOrders(MerchantOrderPageReqDTO request) {
        MerchantOrderPageReqDTO effective = request == null ? new MerchantOrderPageReqDTO() : request;

        Long requestedLocationId = effective.getLocationId();
        if (requestedLocationId != null) {
            StaffContext.requireLocation(requestedLocationId);
        }
        Optional<Set<Long>> scopeOpt = StaffContext.locationScope();
        List<Long> scopeLocationIds = null;
        if (scopeOpt.isPresent()) {
            Set<Long> scope = scopeOpt.get();
            if (scope.isEmpty()) {
                return new PageResult<>(List.of(), effective.getPageNo(), effective.getPageSize(), 0L);
            }
            scopeLocationIds = List.copyOf(scope);
        }

        List<Long> customerIds = null;
        if (effective.getBuyerPhone() != null && !effective.getBuyerPhone().isBlank()) {
            customerIds = customerApi.findIdsByPhone(effective.getBuyerPhone().trim());
            if (customerIds == null || customerIds.isEmpty()) {
                return new PageResult<>(List.of(), effective.getPageNo(), effective.getPageSize(), 0L);
            }
        }

        LocalDateTime createdFrom = parseDateTime(effective.getCreatedFrom(), false);
        LocalDateTime createdTo = parseDateTime(effective.getCreatedTo(), true);
        String orderNoPrefix = escapeLikePrefix(effective.getOrderNo());
        LocalDateTime now = LocalDateTime.now(clock);

        MerchantOrderQueryBO query = MerchantOrderQueryBO.builder()
                .status(effective.getStatus())
                .fulfillmentType(effective.getFulfillmentType() == null ? null : effective.getFulfillmentType().name())
                .requestedLocationId(requestedLocationId)
                .scopeLocationIds(scopeLocationIds)
                .orderNoPrefix(orderNoPrefix)
                .customerIds(customerIds)
                .createdFrom(createdFrom)
                .createdTo(createdTo)
                .pickupOverdue(effective.getPickupOverdue())
                .nowDate(now.toLocalDate())
                .nowTime(now.toLocalTime())
                .build();

        Page<Order> pageParam = effective.toPage(SORT_COLUMNS, SortOrder.desc("createdAt"), SortOrder.desc("id"));
        IPage<Order> pageResult = orderMapper.selectShopOrdersPage(pageParam, query);
        List<Order> shops = pageResult.getRecords();
        if (shops.isEmpty()) {
            return new PageResult<>(List.of(), effective.getPageNo(), effective.getPageSize(), pageResult.getTotal());
        }

        List<Long> shopIds = shops.stream().map(Order::getId).toList();
        List<Order> allItems = orderMapper.selectItemsByShopIds(shopIds);
        Map<Long, List<Order>> itemsByShopId = allItems.stream()
                .collect(Collectors.groupingBy(Order::getParentOrderId));
        Map<Long, ItemSnapshot> snapshots = loadSnapshots(allItems);
        Map<Long, LocationInfo> locations = loadLocations(shops);
        Map<Long, CustomerBriefDTO> customers = loadCustomers(shops);

        List<MerchantOrderListItemRspDTO> list = shops.stream()
                .map(shop -> {
                    List<Order> shopItems = itemsByShopId.getOrDefault(shop.getId(), List.of());
                    Map<Long, Integer> shippedByItemId = resolveListShippedQuantities(shop, shopItems);
                    return OrderQueryConvert.toMerchantListItem(
                            shop,
                            locations,
                            customers.get(shop.getCustomerId()),
                            shopItems,
                            snapshots,
                            shippedByItemId,
                            now,
                            objectStorage);
                })
                .toList();

        return new PageResult<>(list, effective.getPageNo(), effective.getPageSize(), pageResult.getTotal());
    }

    @Override
    public MerchantOrderDetailRspDTO getDetail(long shopOrderId) {
        Order shop = orderMapper.selectShopOrderByIdOnly(shopOrderId);
        if (shop == null) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        requireShopAccess(shop);

        List<Order> items = orderMapper.selectItemsByShopId(shop.getId(), shop.getLocationId());
        Map<Long, ItemSnapshot> snapshots = loadSnapshots(items);
        Map<Long, LocationInfo> locations = loadLocations(List.of(shop));
        CustomerBriefDTO customer = loadCustomers(List.of(shop)).get(shop.getCustomerId());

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
        List<OrderOperateLog> logs = orderOperateLogMapper.selectShopLogs(shop.getId(), shop.getLocationId());

        return OrderQueryConvert.toMerchantDetail(
                shop,
                locations,
                customer,
                items,
                snapshots,
                shippedByItemId,
                shippingAddress,
                pickupCode,
                shipments,
                logs,
                LocalDateTime.now(clock),
                objectStorage);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SellerRemarkRspDTO updateSellerRemark(long shopOrderId, SellerRemarkUpdateReqDTO request) {
        StaffAccess staff = StaffContext.require();
        Order shop = orderMapper.selectShopOrderByIdForUpdate(shopOrderId);
        if (shop == null) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        requireShopAccess(shop);

        String newRemark = normalizeRemark(request == null ? null : request.getSellerRemark());
        String oldRemark = shop.getSellerRemark();
        LocalDateTime now = LocalDateTime.now(clock);

        shop.setSellerRemark(newRemark);
        shop.setUpdatedAt(now);
        shop.setUpdatedBy(staff.staffId());
        if (orderMapper.updateShopSellerRemark(shop) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }

        OrderOperateLog log = OrderQueryConvert.buildSellerRemarkLog(
                shop, idGenerator.nextId(), oldRemark, newRemark, now, staff.staffId());
        if (orderOperateLogMapper.insertShopLog(log, shop.getLocationId()) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        return OrderQueryConvert.toSellerRemarkRsp(shop);
    }

    private void requireShopAccess(Order shop) {
        if (shop.getLocationId() != null) {
            StaffContext.requireLocation(shop.getLocationId());
        }
        if (OrderFulfillmentType.PICKUP.name().equals(shop.getFulfillmentType())
                && shop.getPickupLocationId() != null
                && !Objects.equals(shop.getPickupLocationId(), shop.getLocationId())) {
            StaffContext.requireLocation(shop.getPickupLocationId());
        }
    }

    private Map<Long, Integer> resolveListShippedQuantities(Order shop, List<Order> shopItems) {
        if (!OrderFulfillmentType.EXPRESS.name().equals(shop.getFulfillmentType())) {
            return Map.of();
        }
        OrderStatus status = shop.getStatus();
        if (status == OrderStatus.SHIPPED || status == OrderStatus.RECEIVED || status == OrderStatus.COMPLETED) {
            Map<Long, Integer> shipped = new HashMap<>(shopItems.size());
            for (Order item : shopItems) {
                shipped.put(item.getId(), item.getQuantity() == null ? 0 : item.getQuantity());
            }
            return shipped;
        }
        if (status == OrderStatus.PAID) {
            return shipmentApi.sumShippedQtyByShopOrderId(shop.getId());
        }
        return Map.of();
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

    private Map<Long, CustomerBriefDTO> loadCustomers(List<Order> shops) {
        Set<Long> customerIds = shops.stream()
                .map(Order::getCustomerId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (customerIds.isEmpty()) {
            return Map.of();
        }
        return customerApi.findBriefs(customerIds);
    }

    private LocalDateTime parseDateTime(String text, boolean endOfDay) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.trim();
        try {
            if (trimmed.length() == 10) {
                LocalDate date = LocalDate.parse(trimmed);
                return endOfDay ? LocalDateTime.of(date, LocalTime.of(23, 59, 59, 999_000_000)) : date.atStartOfDay();
            }
            return LocalDateTime.ofInstant(ApiDateTime.parse(trimmed, clock.getZone()), clock.getZone());
        } catch (DateTimeParseException e) {
            throw new BizException(CommonErrorCode.PARAM_INVALID);
        }
    }

    private static String escapeLikePrefix(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim()
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    private static String normalizeRemark(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
