package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.auth.api.CustomerApi;
import com.chainstore.auth.api.dto.CustomerBriefDTO;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.storage.ObjectStorage;
import com.chainstore.common.web.PageResult;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemDTO;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.MerchantOrderQueryBO;
import com.chainstore.order.dto.MerchantOrderDetailRspDTO;
import com.chainstore.order.dto.MerchantOrderListItemRspDTO;
import com.chainstore.order.dto.MerchantOrderPageReqDTO;
import com.chainstore.order.dto.SellerRemarkRspDTO;
import com.chainstore.order.dto.SellerRemarkUpdateReqDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderAddressMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderAddress;
import com.chainstore.order.model.OrderOperateLog;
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
import org.springframework.beans.factory.ObjectProvider;

class MerchantOrderServiceImplTest {

    // 2026-12-16 15:00:00 +08:00
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-16T07:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private final OrderMapper orderMapper = mock(OrderMapper.class);
    private final ItemSnapshotMapper itemSnapshotMapper = mock(ItemSnapshotMapper.class);
    private final OrderAddressMapper orderAddressMapper = mock(OrderAddressMapper.class);
    private final OrderOperateLogMapper orderOperateLogMapper = mock(OrderOperateLogMapper.class);
    private final StoreLocationApi storeLocationApi = mock(StoreLocationApi.class);
    private final CustomerApi customerApi = mock(CustomerApi.class);
    private final PickupCodeApi pickupCodeApi = mock(PickupCodeApi.class);
    private final ShipmentApi shipmentApi = mock(ShipmentApi.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<ObjectStorage> objectStorage = mock(ObjectProvider.class);
    private final SnowflakeIdGenerator idGenerator = mock(SnowflakeIdGenerator.class);
    private final AtomicLong idSeq = new AtomicLong(50000L);

    private final MerchantOrderServiceImpl service = new MerchantOrderServiceImpl(
            orderMapper, itemSnapshotMapper, orderAddressMapper, orderOperateLogMapper,
            storeLocationApi, customerApi, pickupCodeApi, shipmentApi, objectStorage,
            idGenerator, clock);

    @BeforeEach
    void setUp() {
        when(idGenerator.nextId()).thenAnswer(inv -> idSeq.incrementAndGet());
        LocationInfo store = new LocationInfo();
        store.setId(201L);
        store.setName("静安店");
        store.setAddress("南京西路 100 号");
        store.setPhone("021-62001234");
        when(storeLocationApi.findByIds(any())).thenReturn(List.of(store));
    }

    @AfterEach
    void tearDown() {
        StaffContext.clear();
    }

    @Test
    void pageOrdersRejectsUnauthorizedLocationId() {
        StaffContext.set(new StaffAccess(10L, 10L, "STORE_MANAGER", false, Set.of(201L), Set.of("order:view")));
        MerchantOrderPageReqDTO req = new MerchantOrderPageReqDTO();
        req.setLocationId(202L);

        assertThatThrownBy(() -> service.pageOrders(req))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(CommonErrorCode.FORBIDDEN);
        verify(orderMapper, never()).selectShopOrdersPage(any(), any());
    }

    @Test
    void pageOrdersShortCircuitsWhenBuyerPhoneNotFound() {
        StaffContext.set(new StaffAccess(1L, 1L, "OWNER", true, Set.of(), Set.of("order:view")));
        when(customerApi.findIdsByPhone("13900009999")).thenReturn(List.of());

        MerchantOrderPageReqDTO req = new MerchantOrderPageReqDTO();
        req.setBuyerPhone("13900009999");

        PageResult<MerchantOrderListItemRspDTO> result = service.pageOrders(req);
        assertThat(result.list()).isEmpty();
        assertThat(result.total()).isZero();
        verify(orderMapper, never()).selectShopOrdersPage(any(), any());
    }

    @Test
    void pageOrdersAppliesStoreScopeBuyerPhoneAndOverdueFlag() {
        StaffContext.set(new StaffAccess(10L, 10L, "STORE_MANAGER", false, Set.of(201L), Set.of("order:view")));
        when(customerApi.findIdsByPhone("13800001111")).thenReturn(List.of(301L));

        Order shop = shopOrder(1001L, 9001L, 201L, 201L, OrderFulfillmentType.PICKUP, OrderStatus.PAID);
        shop.setPickupDate(LocalDate.of(2026, 12, 16));
        shop.setPickupSlotStart(LocalTime.of(10, 0));
        shop.setPickupSlotEnd(LocalTime.of(12, 0)); // 15:00 > 12:00 -> overdue

        Page<Order> pageResp = new Page<>(1, 20, 1);
        pageResp.setRecords(List.of(shop));
        when(orderMapper.selectShopOrdersPage(any(), any())).thenReturn(pageResp);

        Order item = itemOrder(2001L, 1001L, 9001L, 201L, 701L, 2);
        ItemSnapshot snap = ItemSnapshot.builder().title("拿铁").specText("热/大杯").price(2500L).build();
        snap.setId(701L);
        when(orderMapper.selectItemsByShopIds(List.of(1001L))).thenReturn(List.of(item));
        when(itemSnapshotMapper.selectSnapshotsByIds(Set.of(701L))).thenReturn(List.of(snap));
        when(customerApi.findBriefs(Set.of(301L)))
                .thenReturn(Map.of(301L, new CustomerBriefDTO(301L, "138****1111", "张三")));

        MerchantOrderPageReqDTO req = new MerchantOrderPageReqDTO();
        req.setBuyerPhone("13800001111");
        req.setOrderNo("SO2026_1%");
        req.setCreatedFrom("2026-12-16");
        req.setCreatedTo("2026-12-16");
        req.setPickupOverdue(true);

        PageResult<MerchantOrderListItemRspDTO> result = service.pageOrders(req);
        assertThat(result.total()).isEqualTo(1L);
        assertThat(result.list()).hasSize(1);
        MerchantOrderListItemRspDTO dto = result.list().getFirst();
        assertThat(dto.getCustomerMaskedPhone()).isEqualTo("138****1111");
        assertThat(dto.getLocationName()).isEqualTo("静安店");
        assertThat(dto.isPickupOverdue()).isTrue();
        assertThat(dto.getItems()).hasSize(1);

        ArgumentCaptor<MerchantOrderQueryBO> queryCap = ArgumentCaptor.forClass(MerchantOrderQueryBO.class);
        verify(orderMapper).selectShopOrdersPage(any(), queryCap.capture());
        assertThat(queryCap.getValue().getScopeLocationIds()).containsExactly(201L);
        assertThat(queryCap.getValue().getCustomerIds()).containsExactly(301L);
        assertThat(queryCap.getValue().getOrderNoPrefix()).isEqualTo("SO2026\\_1\\%");
        assertThat(queryCap.getValue().getPickupOverdue()).isTrue();
        assertThat(queryCap.getValue().getNowDate()).isEqualTo(LocalDate.of(2026, 12, 16));
        assertThat(queryCap.getValue().getNowTime()).isEqualTo(LocalTime.of(15, 0));
    }

    @Test
    void getDetailReturnsShippedRemainingPromotionShipmentsAndLogs() {
        StaffContext.set(new StaffAccess(10L, 10L, "STORE_MANAGER", false, Set.of(201L), Set.of("order:view")));
        Order shop = shopOrder(1002L, 9002L, 201L, null, OrderFulfillmentType.EXPRESS, OrderStatus.PAID);
        shop.setStatusEx("PARTIAL_SHIPPED");
        shop.setPromotionDetail("{\"fullReductions\":[{\"activityId\":\"88\",\"discountAmount\":500}],"
                + "\"fullReductionAmount\":500,\"memberCouponId\":\"99\",\"couponAmount\":300}");
        shop.setPointsUsed(100);
        shop.setPointsAmount(100L);

        Order item = itemOrder(2002L, 1002L, 9002L, 201L, 702L, 3);
        ItemSnapshot snap = ItemSnapshot.builder().title("挂耳咖啡").specText("10包").price(3000L).build();
        snap.setId(702L);
        OrderAddress addr = new OrderAddress();
        addr.setAddressType("SHIP_TO");
        addr.setName("李四");
        addr.setPhone("13800002222");
        addr.setProvince("上海市");
        addr.setCity("上海市");
        addr.setDistrict("静安区");
        addr.setDetail("南京西路 1 号");

        ShipmentDTO shipment = ShipmentDTO.builder()
                .id(6001L).shopOrderId(1002L).packageSeq(1).companyCode("SF").companyName("顺丰速运")
                .waybillNo("SF123456").shippedAt(LocalDateTime.of(2026, 12, 16, 14, 0))
                .items(List.of(ShipmentItemDTO.builder().id(6101L).shipmentId(6001L).itemOrderId(2002L).quantity(1).build()))
                .build();
        OrderOperateLog log = new OrderOperateLog();
        log.setId(7001L);
        log.setOperateType("PARTIAL_SHIP");
        log.setOperatorType("STAFF");
        log.setOperatorId(10L);

        when(orderMapper.selectShopOrderByIdOnly(1002L)).thenReturn(shop);
        when(orderMapper.selectItemsByShopId(1002L, 201L)).thenReturn(List.of(item));
        when(itemSnapshotMapper.selectSnapshotsByIds(Set.of(702L))).thenReturn(List.of(snap));
        when(customerApi.findBriefs(Set.of(301L)))
                .thenReturn(Map.of(301L, new CustomerBriefDTO(301L, "138****2222", "李四")));
        when(orderAddressMapper.selectShopAddresses(1002L, 201L)).thenReturn(List.of(addr));
        when(shipmentApi.listByShopOrderId(1002L)).thenReturn(List.of(shipment));
        when(shipmentApi.sumShippedQtyByShopOrderId(1002L)).thenReturn(Map.of(2002L, 1));
        when(orderOperateLogMapper.selectShopLogs(1002L, 201L)).thenReturn(List.of(log));

        MerchantOrderDetailRspDTO detail = service.getDetail(1002L);
        assertThat(detail.getItems()).hasSize(1);
        assertThat(detail.getItems().getFirst().getShippedQty()).isEqualTo(1);
        assertThat(detail.getItems().getFirst().getRemainingShipQty()).isEqualTo(2);
        assertThat(detail.getPromotionSummary().getFullReductionAmount()).isEqualTo(500L);
        assertThat(detail.getPromotionSummary().getCouponAmount()).isEqualTo(300L);
        assertThat(detail.getPromotionSummary().getMemberCouponId()).isEqualTo(99L);
        assertThat(detail.getPromotionSummary().getPointsUsed()).isEqualTo(100);
        assertThat(detail.getShippingAddress().getName()).isEqualTo("李四");
        assertThat(detail.getShipments()).hasSize(1);
        assertThat(detail.getOperateLogs()).hasSize(1);
    }

    @Test
    void getDetailMasksPickupCodeAndChecksPickupLocationPermission() {
        StaffContext.set(new StaffAccess(10L, 10L, "STORE_MANAGER", false, Set.of(201L), Set.of("order:view")));
        Order shop = shopOrder(1003L, 9003L, 201L, 202L, OrderFulfillmentType.PICKUP, OrderStatus.PAID);
        when(orderMapper.selectShopOrderByIdOnly(1003L)).thenReturn(shop);

        assertThatThrownBy(() -> service.getDetail(1003L))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(CommonErrorCode.FORBIDDEN);

        shop.setPickupLocationId(201L);
        when(orderMapper.selectItemsByShopId(1003L, 201L)).thenReturn(List.of());
        when(customerApi.findBriefs(Set.of(301L))).thenReturn(Map.of());
        when(pickupCodeApi.findByShopOrderId(1003L)).thenReturn(Optional.of(PickupCodeDTO.builder()
                .id(8001L).shopOrderId(1003L).locationId(201L).code("123456789012")
                .status(PickupCodeStatus.UNUSED).build()));
        when(orderOperateLogMapper.selectShopLogs(1003L, 201L)).thenReturn(List.of());

        MerchantOrderDetailRspDTO detail = service.getDetail(1003L);
        assertThat(detail.getPickupCode()).isNotNull();
        assertThat(detail.getPickupCode().getMaskedCode()).isEqualTo("1234****9012");
        assertThat(detail.getPickupCode().getStatus()).isEqualTo("UNUSED");
    }

    @Test
    void updateSellerRemarkPersistsAndLogsChange() {
        StaffContext.set(new StaffAccess(10L, 10L, "STORE_MANAGER", false, Set.of(201L), Set.of("order:manage")));
        Order shop = shopOrder(1004L, 9004L, 201L, null, OrderFulfillmentType.EXPRESS, OrderStatus.PAID);
        shop.setSellerRemark("旧备注");
        when(orderMapper.selectShopOrderByIdForUpdate(1004L)).thenReturn(shop);
        when(orderMapper.updateShopSellerRemark(any())).thenReturn(1);
        when(orderOperateLogMapper.insertShopLog(any(), eq(201L))).thenReturn(1);

        SellerRemarkRspDTO rsp = service.updateSellerRemark(1004L, new SellerRemarkUpdateReqDTO("  加急发货  "));
        assertThat(rsp.getShopOrderId()).isEqualTo(1004L);
        assertThat(rsp.getSellerRemark()).isEqualTo("加急发货");

        ArgumentCaptor<OrderOperateLog> logCap = ArgumentCaptor.forClass(OrderOperateLog.class);
        verify(orderOperateLogMapper).insertShopLog(logCap.capture(), eq(201L));
        assertThat(logCap.getValue().getOperateType()).isEqualTo("SELLER_REMARK");
        assertThat(logCap.getValue().getFromContent()).contains("旧备注");
        assertThat(logCap.getValue().getToContent()).contains("加急发货");
    }

    @Test
    void updateSellerRemarkThrowsNotFoundWhenMissing() {
        StaffContext.set(new StaffAccess(10L, 10L, "OWNER", true, Set.of(), Set.of("order:manage")));
        when(orderMapper.selectShopOrderByIdForUpdate(9999L)).thenReturn(null);

        assertThatThrownBy(() -> service.updateSellerRemark(9999L, new SellerRemarkUpdateReqDTO("备注")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(OrderErrorCode.ORDER_NOT_FOUND);
    }

    private Order shopOrder(long id, long payId, long locId, Long pickupLocId,
            OrderFulfillmentType type, OrderStatus status) {
        Order shop = new Order();
        shop.setId(id);
        shop.setOrderNo("SO" + id);
        shop.setLevel(OrderLevel.SHOP);
        shop.setParentOrderId(payId);
        shop.setPayOrderId(payId);
        shop.setCustomerId(301L);
        shop.setMemberId(401L);
        shop.setLocationId(locId);
        shop.setPickupLocationId(pickupLocId);
        shop.setFulfillmentType(type.name());
        shop.setQuantity(2);
        shop.setGoodsAmount(5000L);
        shop.setPromotionAmount(0L);
        shop.setPointsUsed(0);
        shop.setPointsAmount(0L);
        shop.setFreightAmount(0L);
        shop.setPayAmount(5000L);
        shop.setStatus(status);
        shop.setVisible(true);
        shop.setVersion(0);
        shop.setCreatedAt(LocalDateTime.of(2026, 12, 16, 10, 0));
        return shop;
    }

    private Order itemOrder(long id, long shopId, long payId, long locId, long snapId, int qty) {
        Order item = new Order();
        item.setId(id);
        item.setOrderNo("IO" + id);
        item.setLevel(OrderLevel.ITEM);
        item.setParentOrderId(shopId);
        item.setPayOrderId(payId);
        item.setCustomerId(301L);
        item.setMemberId(401L);
        item.setLocationId(locId);
        item.setProductId(501L);
        item.setSkuId(601L);
        item.setSnapshotId(snapId);
        item.setQuantity(qty);
        item.setGoodsAmount(qty * 2500L);
        item.setPromotionAmount(0L);
        item.setPointsAmount(0L);
        item.setPayAmount(qty * 2500L);
        item.setStatus(OrderStatus.PAID);
        return item;
    }
}
