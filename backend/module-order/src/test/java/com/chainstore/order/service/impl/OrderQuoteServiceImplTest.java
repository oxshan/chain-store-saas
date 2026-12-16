package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.fulfillment.api.FreightApi;
import com.chainstore.marketing.api.MarketingPricingApi;
import com.chainstore.marketing.api.dto.ApplicableCouponDTO;
import com.chainstore.marketing.api.dto.CouponQuoteDTO;
import com.chainstore.marketing.api.dto.FullReductionHitDTO;
import com.chainstore.marketing.api.dto.FullReductionQuoteDTO;
import com.chainstore.marketing.api.dto.LineDiscountDTO;
import com.chainstore.marketing.api.dto.PricingItemAfterFullReductionDTO;
import com.chainstore.marketing.api.dto.PricingItemDTO;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.member.api.dto.PointsQuoteDTO;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.bo.OrderQuoteBO;
import com.chainstore.order.dto.OrderPreviewReqDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.product.api.dto.SellableSku;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OrderQuoteServiceImplTest {

    private final MarketingPricingApi marketing = mock(MarketingPricingApi.class);
    private final MemberApi members = mock(MemberApi.class);
    private final PointsApi points = mock(PointsApi.class);
    private final FreightApi freight = mock(FreightApi.class);
    private final OrderQuoteServiceImpl service = new OrderQuoteServiceImpl(marketing, members, points, freight);
    private final OrderPreviewReqDTO request = new OrderPreviewReqDTO();
    private final SellableSku sku = SellableSku.builder().hqProductId(41L).skuId(51L).price(101L).build();
    private final List<CheckoutItemBO> items = List.of(new CheckoutItemBO(31L, sku, 1, List.of()),
            new CheckoutItemBO(32L, sku, 2, List.of()));
    private final List<PricingItemAfterFullReductionDTO> after = List.of(
            new PricingItemAfterFullReductionDTO(41, 51, 98), new PricingItemAfterFullReductionDTO(41, 51, 195));

    @BeforeEach
    void setup() {
        request.setStoreId(11L);
        request.setFulfillmentType(OrderFulfillmentType.PICKUP);
        when(marketing.quoteFullReduction(eq(11L), anyList())).thenReturn(
                new FullReductionQuoteDTO(10, hits(), List.of(share(1, 7), share(0, 3))));
        when(marketing.listApplicableCoupons(21, 11, after)).thenReturn(List.of(ApplicableCouponDTO.builder()
                .memberCouponId(61).usable(true).estimatedDiscountAmount(20).build()));
    }

    @Test
    void alignsShuffledDiscountsByIndexEvenForTheSameSkuAndConservesRemainders() {
        request.setMemberCouponId(61L);
        request.setRequestedPoints(10);
        when(marketing.quoteCoupon(21, 11, 61, after))
                .thenReturn(new CouponQuoteDTO(61, 71, "抵扣", 20, List.of(share(1, 14), share(0, 6))));
        when(members.findMemberId(21)).thenReturn(Optional.of(81L));
        when(points.quoteDeduction(81, 273, Integer.MAX_VALUE)).thenReturn(new PointsQuoteDTO(136, 136));
        when(points.quoteDeduction(81, 273, 10)).thenReturn(new PointsQuoteDTO(10, 10));

        OrderQuoteBO quote = service.quote(21, request, items);
        verify(marketing).quoteFullReduction(11, List.of(new PricingItemDTO(41, 51, 101), new PricingItemDTO(41, 51, 202)));
        assertThat(quote.getItems()).containsExactly(new PricingAmounts(1, 101L, 3L, 6L, 3, 3L, 0L, 89L),
                new PricingAmounts(2, 202L, 7L, 14L, 7, 7L, 0L, 174L));
        assertThat(quote.getTotals()).isEqualTo(new PricingAmounts(3, 303L, 10L, 20L, 10, 10L, 0L, 263L));
        assertThat(quote.getMaxPoints()).isEqualTo(new PointsQuoteDTO(136, 136));
        verifyNoInteractions(freight);
    }

    @Test
    void malformedReductionsNeverReachPointsOrFreight() {
        for (List<LineDiscountDTO> malformed : List.of(
                List.of(share(0, 10)),
                List.of(share(1, 7), share(1, 3)),
                List.of(share(-1, 7), share(0, 3)),
                List.of(share(2, 7), share(0, 3)),
                List.of(share(0, -1), share(1, 11)),
                List.of(share(0, 1), share(1, 7)),
                List.of(new LineDiscountDTO(0, 42, 51, 3), share(1, 7)),
                List.of(new LineDiscountDTO(0, 41, 52, 3), share(1, 7)))) {
            when(marketing.quoteFullReduction(eq(11L), anyList()))
                    .thenReturn(new FullReductionQuoteDTO(10, hits(), malformed));
            assertInvalidQuote();
        }
        verifyNoInteractions(members, points, freight);
    }

    @Test
    void couponCannotRepeatAnIndexOrOverdrawAReducedLine() {
        request.setMemberCouponId(61L);
        when(marketing.quoteCoupon(21, 11, 61, after))
                .thenReturn(new CouponQuoteDTO(61, 71, "抵扣", 20, List.of(share(0, 10), share(0, 10))));
        assertInvalidQuote();
        when(marketing.listApplicableCoupons(21, 11, after)).thenReturn(List.of(ApplicableCouponDTO.builder()
                .memberCouponId(61).usable(true).estimatedDiscountAmount(100).build()));
        when(marketing.quoteCoupon(21, 11, 61, after))
                .thenReturn(new CouponQuoteDTO(61, 71, "抵扣", 100, List.of(share(0, 99), share(1, 1))));
        assertInvalidQuote();
        verifyNoInteractions(members, points, freight);
    }

    @Test
    void onlyConfirmedNonMembersHaveZeroPointsWhenLookupFails() {
        request.setRequestedPoints(Integer.MAX_VALUE);
        when(members.findMemberId(21)).thenReturn(Optional.empty()).thenThrow(new IllegalStateException("查询失败"));
        OrderQuoteBO quote = service.quote(21, request, items);
        assertThat(quote.getMaxPoints()).isEqualTo(new PointsQuoteDTO(0, 0));
        assertThat(quote.getTotals().payAmount()).isEqualTo(293L);
        assertThatThrownBy(() -> service.quote(21, request, items)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(points, freight);
    }

    private void assertInvalidQuote() {
        assertThatThrownBy(() -> service.quote(21, request, items)).isInstanceOf(BizException.class)
                .extracting(failure -> ((BizException) failure).errorCode()).isEqualTo(OrderErrorCode.QUOTE_INVALID);
    }

    private List<FullReductionHitDTO> hits() {
        return List.of(new FullReductionHitDTO(91, "满减", 300, 10));
    }

    private LineDiscountDTO share(int index, long amount) {
        return new LineDiscountDTO(index, 41, 51, amount);
    }
}
