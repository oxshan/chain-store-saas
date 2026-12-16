package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.auth.api.dto.CustomerBriefDTO;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.notification.NotificationPublisher;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.sms.SmsTemplate;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.dto.PickupPreviewRspDTO;
import com.chainstore.order.dto.PickupRecordPageReqDTO;
import com.chainstore.order.dto.PickupVerifyReqDTO;
import com.chainstore.order.dto.PickupVerifyRspDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantSettingApi;
import com.chainstore.platform.api.MerchantSettings;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MerchantPickupServiceImplTest {

    // 2026-12-16 12:00:00 +08:00
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-16T04:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private final PickupCodeApi pickupCodeApi = mock(PickupCodeApi.class);
    private final OrderMapper orderMapper = mock(OrderMapper.class);
    private final ItemSnapshotMapper itemSnapshotMapper = mock(ItemSnapshotMapper.class);
    private final OrderOperateLogMapper orderOperateLogMapper = mock(OrderOperateLogMapper.class);
    private final StoreLocationApi storeLocationApi = mock(StoreLocationApi.class);
    private final CustomerApi customerApi = mock(CustomerApi.class);
    private final MerchantSettingApi merchantSettingApi = mock(MerchantSettingApi.class);
    private final NotificationPublisher notificationPublisher = mock(NotificationPublisher.class);
    private final SnowflakeIdGenerator idGenerator = mock(SnowflakeIdGenerator.class);
    private final AtomicLong idSeq = new AtomicLong(10000L);

    private final MerchantPickupServiceImpl service = new MerchantPickupServiceImpl(
            pickupCodeApi, orderMapper, itemSnapshotMapper, orderOperateLogMapper,
            storeLocationApi, customerApi, merchantSettingApi, notificationPublisher,
            idGenerator, clock, mock(OrderAfterSaleService.class));

    @BeforeEach
    void setUp() {
        when(idGenerator.nextId()).thenAnswer(inv -> idSeq.incrementAndGet());
        when(merchantSettingApi.currentReadOnly()).thenReturn(new MerchantSettings(
                15, 7, 1, 100, 50, 7, 0, 3, true, true, InventoryMode.PER_STORE, true));
        LocationInfo store = new LocationInfo();
        store.setId(201L);
        store.setName("静安店");
        when(storeLocationApi.findByIds(any())).thenReturn(List.of(store));
    }

    @AfterEach
    void tearDown() {
        StaffContext.clear();
    }

    @Test
    void previewMarksOutsidePickupSlotWhenEarlyOrLate() {
        StaffContext.set(new StaffAccess(1L, 1L, "CLERK", false, Set.of(201L), Set.of("pickup:verify")));
        PickupCodeDTO codeDto = PickupCodeDTO.builder()
                .id(11L).shopOrderId(100L).locationId(201L).code("111122223333")
                .status(PickupCodeStatus.UNUSED).build();
        when(pickupCodeApi.findByCode("111122223333")).thenReturn(Optional.of(codeDto));

        Order shop = shopOrder(100L, 50L, 201L, LocalDate.of(2026, 12, 16),
                LocalTime.of(14, 0), LocalTime.of(15, 0));
        Order item = itemOrder(101L, 100L, 50L, 201L, 701L);
        ItemSnapshot snap = ItemSnapshot.builder().title("手冲咖啡").specText("大杯").price(2800L).build();
        snap.setId(701L);
        when(orderMapper.selectShopOrderByIdOnly(100L)).thenReturn(shop);
        when(orderMapper.selectItemsByShopId(100L, 201L)).thenReturn(List.of(item));
        when(itemSnapshotMapper.selectSnapshotsByIds(Set.of(701L))).thenReturn(List.of(snap));
        when(customerApi.findBriefs(List.of(301L)))
                .thenReturn(Map.of(301L, new CustomerBriefDTO(301L, "138****8000", "张三")));

        // 12:00 早于 14:00-15:00
        PickupPreviewRspDTO earlyPreview = service.previewByCode("111122223333");
        assertThat(earlyPreview.isOutsidePickupSlot()).isTrue();
        assertThat(earlyPreview.getOutsidePickupSlotTip()).contains("早于");
        assertThat(earlyPreview.getCustomerMaskedPhone()).isEqualTo("138****8000");

        // 12:00 晚于 09:00-10:00
        shop.setPickupSlotStart(LocalTime.of(9, 0));
        shop.setPickupSlotEnd(LocalTime.of(10, 0));
        PickupPreviewRspDTO latePreview = service.previewByCode("111122223333");
        assertThat(latePreview.isOutsidePickupSlot()).isTrue();
        assertThat(latePreview.getOutsidePickupSlotTip()).contains("超过");

        // 12:00 处于 11:00-13:00 时段内
        shop.setPickupSlotStart(LocalTime.of(11, 0));
        shop.setPickupSlotEnd(LocalTime.of(13, 0));
        PickupPreviewRspDTO insidePreview = service.previewByCode("111122223333");
        assertThat(insidePreview.isOutsidePickupSlot()).isFalse();
        assertThat(insidePreview.getOutsidePickupSlotTip()).isNull();
    }

    @Test
    void crossStoreStaffRejectedOnPreviewVerifyAndRecords() {
        StaffContext.set(new StaffAccess(2L, 2L, "CLERK", false, Set.of(999L), Set.of("pickup:verify")));
        PickupCodeDTO codeDto = PickupCodeDTO.builder()
                .id(11L).shopOrderId(100L).locationId(201L).code("111122223333")
                .status(PickupCodeStatus.UNUSED).build();
        when(pickupCodeApi.findByCode("111122223333")).thenReturn(Optional.of(codeDto));

        assertThatThrownBy(() -> service.previewByCode("111122223333"))
                .isInstanceOfSatisfying(BizException.class,
                        ex -> assertThat(ex.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));

        assertThatThrownBy(() -> service.verify(new PickupVerifyReqDTO("111122223333")))
                .isInstanceOfSatisfying(BizException.class,
                        ex -> assertThat(ex.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));

        PickupRecordPageReqDTO query = new PickupRecordPageReqDTO();
        query.setLocationId(201L);
        assertThatThrownBy(() -> service.listVerifiedRecords(query))
                .isInstanceOfSatisfying(BizException.class,
                        ex -> assertThat(ex.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
    }

    @Test
    void verifyOutsideSlotSucceedsTransitionsToReceivedAndPublishesSms() {
        StaffContext.set(new StaffAccess(88L, 88L, "CLERK", false, Set.of(201L), Set.of("pickup:verify")));
        LocalDateTime now = LocalDateTime.now(clock);
        PickupCodeDTO found = PickupCodeDTO.builder()
                .id(11L).shopOrderId(100L).locationId(201L).code("111122223333")
                .status(PickupCodeStatus.UNUSED).build();
        PickupCodeDTO verified = PickupCodeDTO.builder()
                .id(11L).shopOrderId(100L).locationId(201L).code("111122223333")
                .status(PickupCodeStatus.USED).verifiedBy(88L).verifiedAt(now).build();
        when(pickupCodeApi.findByCode("111122223333")).thenReturn(Optional.of(found));
        when(pickupCodeApi.verify("111122223333", 201L, 88L)).thenReturn(verified);

        Order shop = shopOrder(100L, 50L, 201L, LocalDate.of(2026, 12, 16),
                LocalTime.of(14, 0), LocalTime.of(15, 0));
        Order item = itemOrder(101L, 100L, 50L, 201L, 701L);
        Order pay = new Order();
        pay.setId(50L);
        pay.setLevel(OrderLevel.PAY);
        pay.setStatus(OrderStatus.PAID);
        pay.setVersion(1);

        when(orderMapper.selectShopOrderByIdForUpdate(100L)).thenReturn(shop);
        when(orderMapper.selectItemsByShopIdForUpdate(100L, 201L)).thenReturn(List.of(item));
        when(orderMapper.updateItemFulfillment(item, OrderStatus.PAID)).thenReturn(1);
        when(orderMapper.updateShopFulfillment(shop, OrderStatus.PAID)).thenReturn(1);
        when(orderMapper.selectPayOrderByIdForUpdate(50L)).thenReturn(pay);
        when(orderMapper.selectShopOrdersByPayId(50L)).thenReturn(List.of(shop));
        when(orderMapper.updatePayFulfillment(pay, OrderStatus.PAID)).thenReturn(1);
        when(orderOperateLogMapper.insertItemLog(any(), eq(201L))).thenReturn(1);
        when(orderOperateLogMapper.insertShopLog(any(), eq(201L))).thenReturn(1);
        when(orderOperateLogMapper.insertPayLog(any())).thenReturn(1);
        when(customerApi.findNotificationPhone(301L)).thenReturn(Optional.of("13800138000"));

        PickupVerifyRspDTO rsp = service.verify(new PickupVerifyReqDTO("111122223333"));

        assertThat(rsp.getOrderStatus()).isEqualTo(OrderStatus.RECEIVED);
        assertThat(rsp.isOutsidePickupSlot()).isTrue();
        assertThat(shop.getStatus()).isEqualTo(OrderStatus.RECEIVED);
        assertThat(shop.getReceiveType()).isEqualTo("PICKUP_VERIFY");
        assertThat(shop.getExpiredAt()).isEqualTo(now.plusDays(7));
        assertThat(pay.getStatus()).isEqualTo(OrderStatus.RECEIVED);

        ArgumentCaptor<OrderOperateLog> shopLogCaptor = ArgumentCaptor.forClass(OrderOperateLog.class);
        verify(orderOperateLogMapper).insertShopLog(shopLogCaptor.capture(), eq(201L));
        assertThat(shopLogCaptor.getValue().getRemark()).isEqualTo("outsidePickupSlot=true");

        verify(notificationPublisher).publish(
                "pickup-verified:SHOP100",
                "13800138000",
                SmsTemplate.PICKUP_VERIFIED,
                Map.of("storeName", "静安店", "verifiedTime", "2026-12-16 12:00"));
    }

    @Test
    void verifyClearsPickupOverdueStatusEx() {
        StaffContext.set(new StaffAccess(88L, 88L, "CLERK", false, Set.of(201L), Set.of("pickup:verify")));
        LocalDateTime now = LocalDateTime.now(clock);
        PickupCodeDTO found = PickupCodeDTO.builder()
                .id(12L).shopOrderId(100L).locationId(201L).code("222233334444")
                .status(PickupCodeStatus.UNUSED).build();
        PickupCodeDTO verified = PickupCodeDTO.builder()
                .id(12L).shopOrderId(100L).locationId(201L).code("222233334444")
                .status(PickupCodeStatus.USED).verifiedBy(88L).verifiedAt(now).build();
        when(pickupCodeApi.findByCode("222233334444")).thenReturn(Optional.of(found));
        when(pickupCodeApi.verify("222233334444", 201L, 88L)).thenReturn(verified);

        Order shop = shopOrder(100L, 50L, 201L, LocalDate.of(2026, 12, 15),
                LocalTime.of(10, 0), LocalTime.of(11, 0));
        shop.setStatusEx("PICKUP_OVERDUE");
        Order item = itemOrder(101L, 100L, 50L, 201L, 701L);
        Order pay = new Order();
        pay.setId(50L);
        pay.setLevel(OrderLevel.PAY);
        pay.setStatus(OrderStatus.PAID);
        pay.setVersion(1);

        when(orderMapper.selectShopOrderByIdForUpdate(100L)).thenReturn(shop);
        when(orderMapper.selectItemsByShopIdForUpdate(100L, 201L)).thenReturn(List.of(item));
        when(orderMapper.updateItemFulfillment(item, OrderStatus.PAID)).thenReturn(1);
        when(orderMapper.updateShopFulfillment(shop, OrderStatus.PAID)).thenReturn(1);
        when(orderMapper.selectPayOrderByIdForUpdate(50L)).thenReturn(pay);
        when(orderMapper.selectShopOrdersByPayId(50L)).thenReturn(List.of(shop));
        when(orderMapper.updatePayFulfillment(pay, OrderStatus.PAID)).thenReturn(1);
        when(orderOperateLogMapper.insertItemLog(any(), eq(201L))).thenReturn(1);
        when(orderOperateLogMapper.insertShopLog(any(), eq(201L))).thenReturn(1);
        when(orderOperateLogMapper.insertPayLog(any())).thenReturn(1);
        when(customerApi.findNotificationPhone(301L)).thenReturn(Optional.empty());

        PickupVerifyRspDTO rsp = service.verify(new PickupVerifyReqDTO("222233334444"));

        assertThat(rsp.getOrderStatus()).isEqualTo(OrderStatus.RECEIVED);
        assertThat(shop.getStatusEx()).isNull();
        assertThat(item.getStatusEx()).isNull();
    }

    private static Order shopOrder(long id, long payId, long locationId, LocalDate date, LocalTime start, LocalTime end) {
        Order shop = new Order();
        shop.setId(id);
        shop.setOrderNo("SHOP" + id);
        shop.setLevel(OrderLevel.SHOP);
        shop.setParentOrderId(payId);
        shop.setPayOrderId(payId);
        shop.setLocationId(locationId);
        shop.setPickupLocationId(locationId);
        shop.setFulfillmentType(OrderFulfillmentType.PICKUP.name());
        shop.setStatus(OrderStatus.PAID);
        shop.setCustomerId(301L);
        shop.setPickupDate(date);
        shop.setPickupSlotStart(start);
        shop.setPickupSlotEnd(end);
        shop.setPayAmount(2800L);
        shop.setVersion(1);
        return shop;
    }

    private static Order itemOrder(long id, long shopId, long payId, long locationId, long snapshotId) {
        Order item = new Order();
        item.setId(id);
        item.setLevel(OrderLevel.ITEM);
        item.setParentOrderId(shopId);
        item.setPayOrderId(payId);
        item.setLocationId(locationId);
        item.setFulfillmentType(OrderFulfillmentType.PICKUP.name());
        item.setStatus(OrderStatus.PAID);
        item.setSnapshotId(snapshotId);
        item.setQuantity(1);
        item.setPayAmount(2800L);
        item.setVersion(1);
        return item;
    }
}
