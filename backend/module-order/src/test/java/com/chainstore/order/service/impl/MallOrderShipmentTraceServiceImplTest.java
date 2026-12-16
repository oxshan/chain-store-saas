package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.fulfillment.api.FulfillmentErrorCode;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.ShipmentTraceApi;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.MerchantStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MallOrderShipmentTraceServiceImplTest {

    private static final String SHOP_CODE = "orange-cake";
    private static final long MERCHANT_ID = 1001L;
    private static final long CUSTOMER_ID = 2001L;
    private static final long SHOP_ORDER_ID = 3001L;
    private static final long SHIPMENT_ID = 4001L;

    private MerchantApi merchantApi;
    private OrderMapper orderMapper;
    private ShipmentApi shipmentApi;
    private ShipmentTraceApi shipmentTraceApi;
    private MallOrderShipmentTraceServiceImpl service;

    @BeforeEach
    void setUp() {
        merchantApi = mock(MerchantApi.class);
        orderMapper = mock(OrderMapper.class);
        shipmentApi = mock(ShipmentApi.class);
        shipmentTraceApi = mock(ShipmentTraceApi.class);
        service = new MallOrderShipmentTraceServiceImpl(
                merchantApi, orderMapper, shipmentApi, shipmentTraceApi);

        MerchantInfo shop = new MerchantInfo(
                MERCHANT_ID,
                SHOP_CODE,
                "橙子烘焙",
                null,
                null,
                null,
                false,
                true,
                true,
                MerchantStatus.ACTIVE,
                LocalDateTime.of(2099, 1, 1, 0, 0),
                true);
        when(merchantApi.requireOpenShop(SHOP_CODE)).thenReturn(shop);
    }

    @Test
    void returnsCachedTracesWhenRefreshIsFalse() {
        when(orderMapper.selectShopOrderByIdOnly(SHOP_ORDER_ID)).thenReturn(visibleOrder(CUSTOMER_ID));
        when(shipmentApi.listByShopOrderId(SHOP_ORDER_ID))
                .thenReturn(List.of(ShipmentDTO.builder().id(SHIPMENT_ID).shopOrderId(SHOP_ORDER_ID).build()));
        ShipmentTraceSummaryDTO expected = ShipmentTraceSummaryDTO.builder()
                .shipmentId(SHIPMENT_ID)
                .shopOrderId(SHOP_ORDER_ID)
                .trackState("3")
                .trackStateName("签收")
                .abnormal(false)
                .traces(List.of())
                .build();
        when(shipmentTraceApi.getTracesByShipmentId(SHIPMENT_ID)).thenReturn(expected);

        ShipmentTraceSummaryDTO actual = service.getTraces(SHOP_CODE, SHOP_ORDER_ID, SHIPMENT_ID, CUSTOMER_ID, false);

        assertThat(actual).isSameAs(expected);
        verify(shipmentTraceApi).getTracesByShipmentId(SHIPMENT_ID);
        verify(shipmentTraceApi, never()).refreshAndListTraces(SHIPMENT_ID);
    }

    @Test
    void refreshesTracesWhenRefreshIsTrue() {
        when(orderMapper.selectShopOrderByIdOnly(SHOP_ORDER_ID)).thenReturn(visibleOrder(CUSTOMER_ID));
        when(shipmentApi.listByShopOrderId(SHOP_ORDER_ID))
                .thenReturn(List.of(ShipmentDTO.builder().id(SHIPMENT_ID).shopOrderId(SHOP_ORDER_ID).build()));
        ShipmentTraceSummaryDTO expected = ShipmentTraceSummaryDTO.builder()
                .shipmentId(SHIPMENT_ID)
                .shopOrderId(SHOP_ORDER_ID)
                .trackState("6")
                .trackStateName("退回")
                .abnormal(true)
                .traces(List.of())
                .build();
        when(shipmentTraceApi.refreshAndListTraces(SHIPMENT_ID)).thenReturn(expected);

        ShipmentTraceSummaryDTO actual = service.getTraces(SHOP_CODE, SHOP_ORDER_ID, SHIPMENT_ID, CUSTOMER_ID, true);

        assertThat(actual).isSameAs(expected);
        verify(shipmentTraceApi).refreshAndListTraces(SHIPMENT_ID);
        verify(shipmentTraceApi, never()).getTracesByShipmentId(SHIPMENT_ID);
    }

    @Test
    void rejectsWhenOrderMissingOrBelongsToAnotherCustomerOrHidden() {
        when(orderMapper.selectShopOrderByIdOnly(SHOP_ORDER_ID)).thenReturn(null);
        assertThatThrownBy(() -> service.getTraces(SHOP_CODE, SHOP_ORDER_ID, SHIPMENT_ID, CUSTOMER_ID, false))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(OrderErrorCode.ORDER_NOT_FOUND);

        when(orderMapper.selectShopOrderByIdOnly(SHOP_ORDER_ID)).thenReturn(visibleOrder(CUSTOMER_ID + 1));
        assertThatThrownBy(() -> service.getTraces(SHOP_CODE, SHOP_ORDER_ID, SHIPMENT_ID, CUSTOMER_ID, false))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(OrderErrorCode.ORDER_NOT_FOUND);

        Order hidden = visibleOrder(CUSTOMER_ID);
        hidden.setVisible(false);
        when(orderMapper.selectShopOrderByIdOnly(SHOP_ORDER_ID)).thenReturn(hidden);
        assertThatThrownBy(() -> service.getTraces(SHOP_CODE, SHOP_ORDER_ID, SHIPMENT_ID, CUSTOMER_ID, false))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(OrderErrorCode.ORDER_NOT_FOUND);
    }

    @Test
    void rejectsWhenShipmentDoesNotBelongToShopOrder() {
        when(orderMapper.selectShopOrderByIdOnly(SHOP_ORDER_ID)).thenReturn(visibleOrder(CUSTOMER_ID));
        when(shipmentApi.listByShopOrderId(SHOP_ORDER_ID))
                .thenReturn(List.of(ShipmentDTO.builder().id(SHIPMENT_ID + 99).shopOrderId(SHOP_ORDER_ID).build()));

        assertThatThrownBy(() -> service.getTraces(SHOP_CODE, SHOP_ORDER_ID, SHIPMENT_ID, CUSTOMER_ID, false))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.SHIPMENT_NOT_FOUND);

        verify(shipmentTraceApi, never()).getTracesByShipmentId(SHIPMENT_ID);
        verify(shipmentTraceApi, never()).refreshAndListTraces(SHIPMENT_ID);
    }

    private Order visibleOrder(long customerId) {
        Order order = new Order();
        order.setId(SHOP_ORDER_ID);
        order.setCustomerId(customerId);
        order.setVisible(true);
        return order;
    }
}
