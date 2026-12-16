package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.storage.ObjectStorage;
import com.chainstore.common.web.CursorCodec;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.fulfillment.api.PickupCodeApi;
import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.OrderCursorBO;
import com.chainstore.order.dto.MallOrderCursorReqDTO;
import com.chainstore.order.dto.MallOrderDetailRspDTO;
import com.chainstore.order.dto.MallOrderListItemRspDTO;
import com.chainstore.order.enums.MallOrderTab;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderAddressMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.MallOrderActionService;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class MallOrderServiceImplTest {

    private final MerchantApi merchantApi = mock(MerchantApi.class);
    private final OrderMapper orderMapper = mock(OrderMapper.class);
    private final ItemSnapshotMapper itemSnapshotMapper = mock(ItemSnapshotMapper.class);
    private final OrderAddressMapper orderAddressMapper = mock(OrderAddressMapper.class);
    private final StoreLocationApi storeLocationApi = mock(StoreLocationApi.class);
    private final PickupCodeApi pickupCodeApi = mock(PickupCodeApi.class);
    private final ShipmentApi shipmentApi = mock(ShipmentApi.class);
    private final MallOrderActionService actionService = mock(MallOrderActionService.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<ObjectStorage> objectStorage = mock(ObjectProvider.class);

    private final MallOrderServiceImpl service = new MallOrderServiceImpl(
            merchantApi, orderMapper, itemSnapshotMapper, orderAddressMapper,
            storeLocationApi, pickupCodeApi, shipmentApi, actionService, objectStorage);

    @BeforeEach
    void setUp() {
        MerchantInfo info = mock(MerchantInfo.class);
        when(info.id()).thenReturn(100L);
        when(merchantApi.requireOpenShop("coffee-shop")).thenReturn(info);
        LocationInfo loc = new LocationInfo();
        loc.setId(201L);
        loc.setName("静安店");
        loc.setAddress("南京西路 100 号");
        loc.setPhone("021-62001234");
        when(storeLocationApi.findByIds(any())).thenReturn(List.of(loc));
    }

    @Test
    void listOrdersSupportsCursorPaginationAndTabMapping() {
        Order o3 = shopOrder(3003L, 9003L, 301L, OrderFulfillmentType.PICKUP, OrderStatus.PAID, true);
        Order o2 = shopOrder(3002L, 9002L, 301L, OrderFulfillmentType.PICKUP, OrderStatus.PAID, true);
        Order o1 = shopOrder(3001L, 9001L, 301L, OrderFulfillmentType.PICKUP, OrderStatus.PAID, true);

        when(orderMapper.selectShopOrdersForMall(301L, MallOrderTab.PENDING_PICKUP, null, 3))
                .thenReturn(List.of(o3, o2, o1));
        when(orderMapper.selectItemsByShopIds(List.of(3003L, 3002L))).thenReturn(List.of());

        MallOrderCursorReqDTO req = new MallOrderCursorReqDTO();
        req.setTab(MallOrderTab.PENDING_PICKUP);
        req.setPageSize(2);

        CursorPageResult<MallOrderListItemRspDTO> page = service.listOrders("coffee-shop", 301L, req);
        assertThat(page.hasMore()).isTrue();
        assertThat(page.list()).extracting(MallOrderListItemRspDTO::getShopOrderId)
                .containsExactly(3003L, 3002L);
        assertThat(page.nextCursor()).isNotBlank();
        OrderCursorBO decoded = CursorCodec.decode(page.nextCursor(), OrderCursorBO.class);
        assertThat(decoded.getId()).isEqualTo(3002L);
    }

    @Test
    void listOrdersRejectsInvalidCursor() {
        MallOrderCursorReqDTO req = new MallOrderCursorReqDTO();
        req.setCursor(CursorCodec.encode(new OrderCursorBO(-1L)));

        assertThatThrownBy(() -> service.listOrders("coffee-shop", 301L, req))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(CommonErrorCode.CURSOR_INVALID);
    }

    @Test
    void getDetailReturnsFullPickupCodeAndQrPayloadForOwner() {
        Order shop = shopOrder(3010L, 9010L, 301L, OrderFulfillmentType.PICKUP, OrderStatus.PAID, true);
        Order item = new Order();
        item.setId(4010L);
        item.setParentOrderId(3010L);
        item.setSnapshotId(701L);
        item.setQuantity(1);
        item.setPayAmount(2800L);
        ItemSnapshot snap = ItemSnapshot.builder().title("美式").specText("冰").price(2800L).build();
        snap.setId(701L);

        when(orderMapper.selectShopOrderByIdOnly(3010L)).thenReturn(shop);
        when(orderMapper.selectItemsByShopId(3010L, 201L)).thenReturn(List.of(item));
        when(itemSnapshotMapper.selectSnapshotsByIds(Set.of(701L))).thenReturn(List.of(snap));
        when(pickupCodeApi.findByShopOrderId(3010L)).thenReturn(Optional.of(PickupCodeDTO.builder()
                .id(8010L).shopOrderId(3010L).locationId(201L).code("123456789012")
                .status(PickupCodeStatus.UNUSED).build()));

        MallOrderDetailRspDTO detail = service.getDetail("coffee-shop", 3010L, 301L);
        assertThat(detail.getPayOrderId()).isEqualTo(9010L);
        assertThat(detail.getPickupCode()).isNotNull();
        assertThat(detail.getPickupCode().getCode()).isEqualTo("123456789012");
        assertThat(detail.getPickupCode().getQrPayload()).isEqualTo("123456789012");
        assertThat(detail.getPickupLocationAddress()).isEqualTo("南京西路 100 号");
    }

    @Test
    void getDetailRejectsOtherCustomerAndHiddenOrder() {
        Order otherOrder = shopOrder(3011L, 9011L, 999L, OrderFulfillmentType.PICKUP, OrderStatus.PAID, true);
        when(orderMapper.selectShopOrderByIdOnly(3011L)).thenReturn(otherOrder);
        assertThatThrownBy(() -> service.getDetail("coffee-shop", 3011L, 301L))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(OrderErrorCode.ORDER_NOT_FOUND);

        Order hiddenOrder = shopOrder(3012L, 9012L, 301L, OrderFulfillmentType.PICKUP, OrderStatus.COMPLETED, false);
        when(orderMapper.selectShopOrderByIdOnly(3012L)).thenReturn(hiddenOrder);
        assertThatThrownBy(() -> service.getDetail("coffee-shop", 3012L, 301L))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(OrderErrorCode.ORDER_NOT_FOUND);
    }

    @Test
    void confirmReceiveAndSoftDeleteDelegateInMerchantContext() {
        service.softDelete("coffee-shop", 3020L, 301L);
        verify(actionService).softDelete(eq(3020L), eq(301L));
    }

    private Order shopOrder(long id, long payId, long customerId, OrderFulfillmentType type,
            OrderStatus status, boolean visible) {
        Order shop = new Order();
        shop.setId(id);
        shop.setOrderNo("SO" + id);
        shop.setLevel(OrderLevel.SHOP);
        shop.setParentOrderId(payId);
        shop.setPayOrderId(payId);
        shop.setCustomerId(customerId);
        shop.setLocationId(201L);
        shop.setPickupLocationId(type == OrderFulfillmentType.PICKUP ? 201L : null);
        shop.setFulfillmentType(type.name());
        shop.setQuantity(1);
        shop.setGoodsAmount(2800L);
        shop.setPromotionAmount(0L);
        shop.setPointsAmount(0L);
        shop.setFreightAmount(0L);
        shop.setPayAmount(2800L);
        shop.setStatus(status);
        shop.setVisible(visible);
        shop.setCreatedAt(LocalDateTime.of(2026, 12, 16, 10, 0));
        return shop;
    }
}
