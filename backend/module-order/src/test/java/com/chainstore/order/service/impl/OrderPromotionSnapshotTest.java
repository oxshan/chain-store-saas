package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.fulfillment.api.FreightApi;
import com.chainstore.marketing.api.MarketingPricingApi;
import com.chainstore.marketing.api.dto.ApplicableCouponDTO;
import com.chainstore.marketing.api.dto.CouponQuoteDTO;
import com.chainstore.marketing.api.dto.FullReductionHitDTO;
import com.chainstore.marketing.api.dto.FullReductionQuoteDTO;
import com.chainstore.marketing.api.dto.LineDiscountDTO;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.bo.OrderQuoteBO;
import com.chainstore.order.dto.OrderPreviewReqDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.product.api.dto.SellableSku;
import java.util.Collections;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class OrderPromotionSnapshotTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final long COUPON_ID = 9007199254740993L;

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
    void noDiscountHasAnEmptyArrayAndExplicitNullWithoutQuotingACoupon() {
        when(marketing.quoteFullReduction(eq(11L), anyList()))
                .thenReturn(new FullReductionQuoteDTO(0, List.of(), shares(0, 0)));
        OrderQuoteBO quote = service.quote(21, request, items);
        assertThat(JSON.readTree(quote.getPromotionDetail())).isEqualTo(JSON.readTree("""
                {"fullReductions":[],"fullReductionAmount":0,"memberCouponId":null,"couponAmount":0}
                """));
        verify(marketing).quoteFullReduction(eq(11L), anyList());
        verify(marketing).listApplicableCoupons(eq(21L), eq(11L), anyList());
        verifyNoMoreInteractions(marketing);
    }

    @Test
    void snapshotsOnlyActualDiscountsAndVerifiedIdsFromOneQuote() {
        FullReductionHitDTO hit = new FullReductionHitDTO(Long.MAX_VALUE, "活动名称", 95, 3);
        when(marketing.quoteFullReduction(eq(11L), anyList())).thenReturn(new FullReductionQuoteDTO(
                10, List.of(hit, new FullReductionHitDTO(91, "另一活动", 90, 7)), shares(3, 7)));
        CouponQuoteDTO coupon = selectCoupon(20);
        OrderQuoteBO quote = service.quote(21, request, items);
        hit.setDiscountAmount(999);
        coupon.setMemberCouponId(12);
        request.setMemberCouponId(null);
        assertThat(JSON.readTree(quote.getPromotionDetail())).isEqualTo(JSON.readTree("""
                {"fullReductions":[{"activityId":"9223372036854775807","discountAmount":3},
                                   {"activityId":"91","discountAmount":7}],
                 "fullReductionAmount":10,"memberCouponId":"9007199254740993","couponAmount":20}
                """));
        assertThat(quote.getTotals().promotionAmount()).isEqualTo(30);
        verify(marketing).quoteFullReduction(eq(11L), anyList());
        verify(marketing).listApplicableCoupons(eq(21L), eq(11L), anyList());
        verify(marketing).quoteCoupon(eq(21L), eq(11L), eq(COUPON_ID), anyList());
        verifyNoMoreInteractions(marketing);
    }

    @Test
    void keepsVerifiedZeroValueCouponButRejectsASubstitutedIdOrAmount() {
        when(marketing.quoteFullReduction(eq(11L), anyList()))
                .thenReturn(new FullReductionQuoteDTO(0, List.of(), shares(0, 0)));
        CouponQuoteDTO coupon = selectCoupon(0);
        OrderQuoteBO quote = service.quote(21, request, items);
        assertThat(JSON.readTree(quote.getPromotionDetail())).isEqualTo(JSON.readTree("""
                {"fullReductions":[],"fullReductionAmount":0,"memberCouponId":"9007199254740993","couponAmount":0}
                """));
        verify(marketing).quoteCoupon(eq(21L), eq(11L), eq(COUPON_ID), anyList());
        coupon.setMemberCouponId(12);
        assertInvalid(() -> service.quote(21, request, items));
        coupon.setMemberCouponId(COUPON_ID);
        coupon.setDiscountAmount(1);
        coupon.setItemDiscounts(shares(1, 0));
        assertInvalid(() -> service.quote(21, request, items));
    }

    @Test
    void rejectsMissingHitsEvenWhenLineDiscountsMatchTheTotal() {
        when(marketing.quoteFullReduction(eq(11L), anyList()))
                .thenReturn(new FullReductionQuoteDTO(10, List.of(), shares(3, 7)));
        assertInvalid(() -> service.quote(21, request, items));
    }

    @Test
    void rejectsMalformedOrInconsistentActivitiesWithoutWrappingTheSum() {
        FullReductionHitDTO first = new FullReductionHitDTO(1, "活动", 100, 5);
        assertInvalid(() -> new OrderPromotionSnapshot(null, 0, null, 0));
        assertInvalid(() -> new OrderPromotionSnapshot(Collections.singletonList(null), 0, null, 0));
        assertInvalid(() -> new OrderPromotionSnapshot(List.of(first, first), 10, null, 0));
        assertInvalid(() -> new OrderPromotionSnapshot(List.of(first), 6, null, 0));
        assertInvalid(() -> new OrderPromotionSnapshot(List.of(first), 4, null, 0));
        assertInvalid(() -> new OrderPromotionSnapshot(List.of(new FullReductionHitDTO(0, "", 1, 1)), 1, null, 0));
        assertInvalid(() -> new OrderPromotionSnapshot(List.of(new FullReductionHitDTO(2, "", 1, 0)), 0, null, 0));
        assertInvalid(() -> new OrderPromotionSnapshot(List.of(first,
                new FullReductionHitDTO(2, "", 1, -1)), 4, null, 0));
        assertInvalid(() -> new OrderPromotionSnapshot(List.of(first, new FullReductionHitDTO(2, "", 1, Long.MAX_VALUE),
                new FullReductionHitDTO(3, "", 1, Long.MAX_VALUE)), 3, null, 0));
    }

    @Test
    void checksCouponAndShopTotalsAtTheLongLimit() {
        assertInvalid(() -> new OrderPromotionSnapshot(List.of(), 0, 0L, 0));
        assertInvalid(() -> new OrderPromotionSnapshot(List.of(), 0, null, 1));
        assertInvalid(() -> new OrderPromotionSnapshot(List.of(), 0, COUPON_ID, -1));
        var hits = List.of(new FullReductionHitDTO(1, "活动", 1, Long.MAX_VALUE - 1));
        assertInvalid(() -> new OrderPromotionSnapshot(hits, Long.MAX_VALUE - 1, COUPON_ID, 2));
        var snapshot = new OrderPromotionSnapshot(hits, Long.MAX_VALUE - 1, COUPON_ID, 1);
        assertInvalid(() -> snapshot.toJson(Long.MAX_VALUE - 1));
        assertThat(JSON.readTree(snapshot.toJson(Long.MAX_VALUE)).get("fullReductionAmount"))
                .isEqualTo(JSON.readTree("9223372036854775806"));
    }

    private CouponQuoteDTO selectCoupon(long amount) {
        request.setMemberCouponId(COUPON_ID);
        when(marketing.listApplicableCoupons(eq(21L), eq(11L), anyList())).thenReturn(List.of(ApplicableCouponDTO.builder()
                .memberCouponId(COUPON_ID).usable(true).estimatedDiscountAmount(amount).build()));
        CouponQuoteDTO coupon = new CouponQuoteDTO(COUPON_ID, 71, "抵扣", amount, shares(amount, 0));
        when(marketing.quoteCoupon(eq(21L), eq(11L), eq(COUPON_ID), anyList())).thenReturn(coupon);
        return coupon;
    }

    private void assertInvalid(ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOf(BizException.class)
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
