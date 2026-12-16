package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_PICKUP;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_VERIFIABLE;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.api.dto.OrderStatus.COMPLETED;
import static com.chainstore.order.api.dto.OrderStatus.PAID;
import static com.chainstore.order.api.dto.OrderStatus.RECEIVED;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.auth.api.dto.CustomerBriefDTO;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.notification.NotificationPublisher;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.sms.SmsTemplate;
import com.chainstore.common.web.PageResult;
import com.chainstore.fulfillment.api.FulfillmentErrorCode;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.fulfillment.api.dto.PickupRecordQueryDTO;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.convert.OrderPickupConvert;
import com.chainstore.order.dto.PickupPreviewRspDTO;
import com.chainstore.order.dto.PickupRecordPageReqDTO;
import com.chainstore.order.dto.PickupRecordRspDTO;
import com.chainstore.order.dto.PickupVerifyReqDTO;
import com.chainstore.order.dto.PickupVerifyRspDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.MerchantPickupService;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.platform.api.MerchantSettingApi;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 商户后台 / 店员端自提核销服务实现。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MerchantPickupServiceImpl implements MerchantPickupService {

    private static final String TIP_EARLY = "当前早于顾客预约取货时段，请确认是否提前核销";
    private static final String TIP_LATE = "当前已超过顾客预约取货时段，仍可确认核销";
    private static final DateTimeFormatter VERIFIED_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final PickupCodeApi pickupCodeApi;
    private final OrderMapper orderMapper;
    private final ItemSnapshotMapper itemSnapshotMapper;
    private final OrderOperateLogMapper orderOperateLogMapper;
    private final StoreLocationApi storeLocationApi;
    private final CustomerApi customerApi;
    private final MerchantSettingApi merchantSettingApi;
    private final NotificationPublisher notificationPublisher;
    private final SnowflakeIdGenerator idGenerator;
    private final Clock clock;
    private final OrderAfterSaleService afterSales;

    @Override
    public PickupPreviewRspDTO previewByCode(String code) {
        String normalized = code == null ? "" : code.trim();
        PickupCodeDTO pickupCode = pickupCodeApi.findByCode(normalized)
                .orElseThrow(() -> new BizException(FulfillmentErrorCode.PICKUP_CODE_NOT_FOUND));
        StaffContext.requireLocation(pickupCode.getLocationId());

        Order shop = orderMapper.selectShopOrderByIdOnly(pickupCode.getShopOrderId());
        if (shop == null) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        List<Order> items = orderMapper.selectItemsByShopId(shop.getId(), shop.getLocationId());
        Map<Long, ItemSnapshot> snapshots = loadSnapshots(items);
        String locationName = resolveLocationName(pickupCode.getLocationId());
        CustomerBriefDTO customer = customerApi.findBriefs(List.of(shop.getCustomerId())).get(shop.getCustomerId());

        LocalDateTime now = LocalDateTime.now(clock);
        String tip = evaluateOutsidePickupSlotTip(shop, now);
        return OrderPickupConvert.toPreview(
                pickupCode, shop, locationName, customer, items, snapshots, tip != null, tip);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PickupVerifyRspDTO verify(PickupVerifyReqDTO request) {
        StaffAccess staff = StaffContext.require();
        String code = request.getCode().trim();
        PickupCodeDTO found = pickupCodeApi.findByCode(code)
                .orElseThrow(() -> new BizException(FulfillmentErrorCode.PICKUP_CODE_NOT_FOUND));
        StaffContext.requireLocation(found.getLocationId());

        Order shop = orderMapper.selectShopOrderByIdForUpdate(found.getShopOrderId());
        if (shop == null) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        if (!OrderFulfillmentType.PICKUP.name().equals(shop.getFulfillmentType())) {
            throw new BizException(ORDER_NOT_PICKUP);
        }
        Long pickupLocationId = effectivePickupLocationId(shop);
        if (!Objects.equals(found.getLocationId(), pickupLocationId)) {
            throw new BizException(FulfillmentErrorCode.PICKUP_LOCATION_MISMATCH);
        }

        // 先通过 PickupCodeApi.verify 做 CAS 核销，保证并发重放或已核销码优先返回 172003/172004
        PickupCodeDTO verified = pickupCodeApi.verify(code, found.getLocationId(), staff.staffId());
        if (shop.getStatus() != PAID) {
            throw new BizException(ORDER_NOT_VERIFIABLE);
        }

        LocalDateTime now = verified.getVerifiedAt() != null ? verified.getVerifiedAt() : LocalDateTime.now(clock);
        String outsideTip = evaluateOutsidePickupSlotTip(shop, now);
        boolean outsideSlot = outsideTip != null;

        int afterSaleDays = merchantSettingApi.currentReadOnly().afterSaleDays();
        LocalDateTime expiredAt = now.plusDays(afterSaleDays);

        List<Order> items = orderMapper.selectItemsByShopIdForUpdate(shop.getId(), shop.getLocationId());
        if (items.isEmpty()) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (!afterSales.lockFulfillmentReservations(shop, items, Map.of()).isEmpty()) {
            throw new BizException(ORDER_NOT_VERIFIABLE);
        }
        for (Order item : items) {
            if (item.getStatus() != PAID) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            OrderOperateLog itemLog = OrderPickupConvert.markReceived(
                    item, idGenerator.nextId(), now, null, staff.staffId(), outsideSlot);
            if (orderMapper.updateItemFulfillment(item, PAID) != 1) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
            if (orderOperateLogMapper.insertItemLog(itemLog, item.getLocationId()) != 1) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
        }

        OrderOperateLog shopLog = OrderPickupConvert.markReceived(
                shop, idGenerator.nextId(), now, expiredAt, staff.staffId(), outsideSlot);
        if (orderMapper.updateShopFulfillment(shop, PAID) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (orderOperateLogMapper.insertShopLog(shopLog, shop.getLocationId()) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }

        syncPayOrderIfAllReceived(shop.getPayOrderId(), now, staff.staffId(), outsideSlot);

        String locationName = resolveLocationName(found.getLocationId());
        publishVerifiedSms(shop, locationName, now);

        return OrderPickupConvert.toVerifyRsp(verified, shop, locationName, outsideSlot, outsideTip);
    }

    @Override
    public PageResult<PickupRecordRspDTO> listVerifiedRecords(PickupRecordPageReqDTO request) {
        PickupRecordPageReqDTO effective = request == null ? new PickupRecordPageReqDTO() : request;
        List<Long> locationIds = resolveAccessibleLocationIds(effective.getLocationId());

        LocalDate today = LocalDate.now(clock);
        LocalDate fromDate = effective.getFrom();
        LocalDate toDate = effective.getTo();
        if (fromDate == null && toDate == null) {
            fromDate = today;
            toDate = today;
        }
        LocalDateTime verifiedFrom = fromDate == null ? null : fromDate.atStartOfDay();
        LocalDateTime verifiedTo = toDate == null ? null : toDate.plusDays(1).atStartOfDay();

        PickupRecordQueryDTO query = PickupRecordQueryDTO.builder()
                .locationIds(locationIds)
                .verifiedFrom(verifiedFrom)
                .verifiedTo(verifiedTo)
                .pageNo(effective.getPageNo())
                .pageSize(effective.getPageSize())
                .build();
        PageResult<PickupCodeDTO> page = pickupCodeApi.listVerifiedRecords(query);
        if (page.list().isEmpty()) {
            return new PageResult<>(List.of(), page.pageNo(), page.pageSize(), page.total());
        }

        List<Long> shopIds = page.list().stream().map(PickupCodeDTO::getShopOrderId).distinct().toList();
        Map<Long, Order> shopsById = orderMapper.selectShopOrdersByIds(shopIds).stream()
                .collect(Collectors.toMap(Order::getId, Function.identity(), (a, b) -> a));
        List<Order> allItems = orderMapper.selectItemsByShopIds(shopIds);
        Map<Long, List<Order>> itemsByShopId = allItems.stream()
                .collect(Collectors.groupingBy(Order::getParentOrderId));
        Map<Long, ItemSnapshot> snapshots = loadSnapshots(allItems);

        Set<Long> locIds = page.list().stream().map(PickupCodeDTO::getLocationId).collect(Collectors.toSet());
        Map<Long, String> locationNames = storeLocationApi.findByIds(locIds).stream()
                .collect(Collectors.toMap(LocationInfo::getId, LocationInfo::getName, (a, b) -> a));

        Set<Long> customerIds = shopsById.values().stream()
                .map(Order::getCustomerId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, CustomerBriefDTO> customers = customerIds.isEmpty()
                ? Map.of()
                : customerApi.findBriefs(customerIds);

        List<PickupRecordRspDTO> records = page.list().stream()
                .map(rec -> {
                    Order shop = shopsById.get(rec.getShopOrderId());
                    CustomerBriefDTO customer = shop == null ? null : customers.get(shop.getCustomerId());
                    return OrderPickupConvert.toRecord(
                            rec,
                            shop,
                            locationNames.get(rec.getLocationId()),
                            customer,
                            itemsByShopId.getOrDefault(rec.getShopOrderId(), List.of()),
                            snapshots);
                })
                .toList();
        return new PageResult<>(records, page.pageNo(), page.pageSize(), page.total());
    }

    private void syncPayOrderIfAllReceived(long payOrderId, LocalDateTime now, long staffId, boolean outsideSlot) {
        Order pay = orderMapper.selectPayOrderByIdForUpdate(payOrderId);
        if (pay == null || pay.getStatus() == RECEIVED || pay.getStatus() == COMPLETED) {
            return;
        }
        List<Order> shops = orderMapper.selectShopOrdersByPayId(payOrderId);
        boolean allReceived = !shops.isEmpty() && shops.stream()
                .allMatch(s -> s.getStatus() == RECEIVED || s.getStatus() == COMPLETED);
        if (!allReceived) {
            return;
        }
        LocalDateTime maxExpiredAt = shops.stream()
                .map(Order::getExpiredAt)
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElse(null);
        OrderStatus expectedPayStatus = pay.getStatus();
        OrderOperateLog payLog = OrderPickupConvert.markReceived(
                pay, idGenerator.nextId(), now, maxExpiredAt, staffId, outsideSlot);
        if (orderMapper.updatePayFulfillment(pay, expectedPayStatus) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (orderOperateLogMapper.insertPayLog(payLog) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }

    private void publishVerifiedSms(Order shop, String locationName, LocalDateTime verifiedAt) {
        Optional<String> phoneOpt = customerApi.findNotificationPhone(shop.getCustomerId());
        if (phoneOpt.isEmpty()) {
            log.warn("顾客无可用通知手机号，跳过核销完成短信登记: shopOrderId={}", shop.getId());
            return;
        }
        notificationPublisher.publish(
                "pickup-verified:" + shop.getOrderNo(),
                phoneOpt.get(),
                SmsTemplate.PICKUP_VERIFIED,
                Map.of(
                        "storeName", locationName == null ? "自提门店" : locationName,
                        "verifiedTime", VERIFIED_TIME_FMT.format(verifiedAt)));
    }

    private List<Long> resolveAccessibleLocationIds(Long requestedLocationId) {
        if (requestedLocationId != null) {
            StaffContext.requireLocation(requestedLocationId);
            return List.of(requestedLocationId);
        }
        Optional<Set<Long>> scope = StaffContext.locationScope();
        return scope.map(List::copyOf).orElse(null);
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

    private String resolveLocationName(Long locationId) {
        if (locationId == null) {
            return null;
        }
        return storeLocationApi.findByIds(List.of(locationId)).stream()
                .findFirst()
                .map(LocationInfo::getName)
                .orElse(null);
    }

    private static Long effectivePickupLocationId(Order shop) {
        return shop.getPickupLocationId() != null ? shop.getPickupLocationId() : shop.getLocationId();
    }

    static String evaluateOutsidePickupSlotTip(Order shop, LocalDateTime now) {
        if (shop.getPickupDate() == null) {
            return null;
        }
        if (shop.getPickupSlotStart() != null) {
            LocalDateTime slotStart = LocalDateTime.of(shop.getPickupDate(), shop.getPickupSlotStart());
            if (now.isBefore(slotStart)) {
                return TIP_EARLY;
            }
        }
        if (shop.getPickupSlotEnd() != null) {
            LocalDateTime slotEnd = LocalDateTime.of(shop.getPickupDate(), shop.getPickupSlotEnd());
            if (now.isAfter(slotEnd)) {
                return TIP_LATE;
            }
        }
        return null;
    }
}
