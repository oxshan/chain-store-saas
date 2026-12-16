package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.member.api.dto.PointsQuoteDTO;
import com.chainstore.order.bo.OrderQuoteBO;
import com.chainstore.order.dto.OrderPreviewItemReqDTO;
import com.chainstore.order.dto.OrderPreviewReqDTO;
import com.chainstore.order.dto.OrderPreviewRspDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.service.OrderQuoteService;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.MerchantSettingApi;
import com.chainstore.platform.api.MerchantSettings;
import com.chainstore.product.api.SellableSkuApi;
import com.chainstore.product.api.dto.FulfillmentType;
import com.chainstore.product.api.dto.SellableSku;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class OrderPreviewServiceImplTest {

    @Test
    void samplesShanghaiTimeOncePerRequestAndUsesTheLongestLeadAcrossMidnight() {
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(Instant.parse("2026-12-31T15:30:00Z"));
        MerchantApi merchants = mock(MerchantApi.class);
        MerchantInfo merchant = mock(MerchantInfo.class);
        when(merchant.id()).thenReturn(10L);
        when(merchants.requireOpenShop("cake")).thenReturn(merchant);
        MerchantSettingApi settings = mock(MerchantSettingApi.class);
        MerchantSettings rules = mock(MerchantSettings.class);
        when(settings.currentReadOnly()).thenReturn(rules);
        when(rules.pickupEnabled()).thenReturn(true);
        when(rules.expressEnabled()).thenReturn(true);
        StoreLocationApi stores = mock(StoreLocationApi.class);
        when(stores.get(20)).thenReturn(LocationInfo.builder().id(20L).pickupEnabled(true).build());
        when(stores.stockLocation(20)).thenReturn(LocationInfo.builder().id(21L).pickupEnabled(false).build());
        SellableSkuApi skus = mock(SellableSkuApi.class);
        when(skus.resolve(List.of(31L, 32L), 20)).thenReturn(Map.of(31L, sku(31, 30), 32L, sku(32, 0)));
        StockApi stocks = mock(StockApi.class);
        when(stocks.available(21, Set.of(131L, 132L))).thenReturn(Map.of(131L, 1, 132L, 1));
        OrderQuoteService quotes = mock(OrderQuoteService.class);
        OrderPreviewReqDTO request = new OrderPreviewReqDTO();
        request.setStoreId(20L);
        request.setItems(List.of(item(31), item(32)));
        PricingAmounts zero = new PricingAmounts(1, 0L, 0L, 0L, 0, 0L, 0L, 0L);
        when(quotes.quote(eq(40L), eq(request), anyList())).thenAnswer(invocation -> {
            assertThat(MerchantContext.require()).isEqualTo(10L);
            return new OrderQuoteBO(List.of(zero, zero), zero.plus(zero), List.of(), new PointsQuoteDTO(0, 0),
                    new OrderPromotionSnapshot(List.of(), 0, null, 0).toJson(0));
        });
        var checkout = new OrderCheckoutServiceImpl(settings, stores, null, skus, stocks, quotes);
        var previews = new OrderPreviewServiceImpl(merchants, checkout, null, clock);

        request.setFulfillmentType(OrderFulfillmentType.PICKUP);
        OrderPreviewRspDTO pickup = previews.preview("cake", 40, request);
        assertThat(pickup.getEarliestPickupTime()).isEqualTo(LocalDateTime.of(2027, 1, 1, 0, 0));
        assertThat(pickup.getExpectedShipDate()).isNull();
        verify(clock).instant();
        request.setFulfillmentType(OrderFulfillmentType.EXPRESS);
        request.setProvinceCode("330000");
        OrderPreviewRspDTO express = previews.preview("cake", 40, request);
        assertThat(express.getExpectedShipDate()).isEqualTo(LocalDate.of(2027, 1, 1));
        assertThat(express.getEarliestPickupTime()).isNull();
        verify(clock, times(2)).instant();
    }

    private SellableSku sku(long hqId, int lead) {
        return SellableSku.builder().hqSkuId(hqId).skuId(hqId + 100).price(0L).onSale(true)
                .fulfillmentType(FulfillmentType.BOTH).presaleLeadMinutes(lead).build();
    }

    private OrderPreviewItemReqDTO item(long hqId) {
        var item = new OrderPreviewItemReqDTO();
        item.setHqSkuId(hqId);
        item.setQty(1);
        return item;
    }
}
