package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.fulfillment.api.FreightApi;
import com.chainstore.marketing.api.MarketingPricingApi;
import com.chainstore.marketing.api.dto.FullReductionQuoteDTO;
import com.chainstore.marketing.api.dto.LineDiscountDTO;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.dto.OrderPreviewReqDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.product.api.dto.SellableSku;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OrderPromotionSnapshotTest {

    private final MarketingPricingApi marketing = mock(MarketingPricingApi.class);
    private final OrderQuoteServiceImpl service = new OrderQuoteServiceImpl(marketing, mock(MemberApi.class),
            mock(PointsApi.class), mock(FreightApi.class));
    private final OrderPreviewReqDTO request = new OrderPreviewReqDTO();
    private final List<CheckoutItemBO> items = List.of(item(41, 51), item(42, 52));

    @BeforeEach
    void setup() {
        request.setStoreId(11L);
        request.setFulfillmentType(OrderFulfillmentType.PICKUP);
    }

    @Test
    void rejectsMissingHitsEvenWhenLineDiscountsMatchTheTotal() {
        when(marketing.quoteFullReduction(eq(11L), anyList()))
                .thenReturn(new FullReductionQuoteDTO(10, List.of(), shares(3, 7)));
        assertInvalidQuote();
    }

    private void assertInvalidQuote() {
        assertThatThrownBy(() -> service.quote(21, request, items)).isInstanceOf(BizException.class)
                .extracting(failure -> ((BizException) failure).errorCode()).isEqualTo(OrderErrorCode.QUOTE_INVALID);
    }

    private CheckoutItemBO item(long productId, long skuId) {
        SellableSku sku = SellableSku.builder().hqProductId(productId).skuId(skuId).price(100L).build();
        return new CheckoutItemBO(null, sku, 1, List.of());
    }

    private List<LineDiscountDTO> shares(long first, long second) {
        return List.of(new LineDiscountDTO(0, 41, 51, first), new LineDiscountDTO(1, 42, 52, second));
    }
}
