package com.chainstore.order.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.fulfillment.api.FreightApi;
import com.chainstore.fulfillment.api.FreightApi.FreightLine;
import com.chainstore.fulfillment.api.FreightApi.FreightQuote;
import com.chainstore.fulfillment.api.FreightApi.FreightRequest;
import com.chainstore.marketing.api.MarketingErrorCode;
import com.chainstore.marketing.api.MarketingPricingApi;
import com.chainstore.marketing.api.dto.ApplicableCouponDTO;
import com.chainstore.marketing.api.dto.CouponQuoteDTO;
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
import com.chainstore.order.service.OrderQuoteService;
import com.chainstore.product.api.dto.SellableSku;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class OrderQuoteServiceImpl implements OrderQuoteService {

    private final MarketingPricingApi marketing;
    private final MemberApi members;
    private final PointsApi points;
    private final FreightApi freight;

    @Override
    public OrderQuoteBO quote(long customerId, OrderPreviewReqDTO request, List<CheckoutItemBO> items) {
        long storeId = request.getStoreId();
        List<PricingItemDTO> original = items.stream().map(item -> new PricingItemDTO(
                item.getSku().getHqProductId(), item.getSku().getSkuId(), item.goodsAmount())).toList();
        FullReductionQuoteDTO reduction = marketing.quoteFullReduction(storeId, original);
        if (reduction == null) {
            throw new BizException(OrderErrorCode.QUOTE_INVALID);
        }
        long reductionAmount = reduction.getTotalDiscountAmount();
        long[] reductions = align(original, reduction.getItemDiscounts(), reductionAmount);
        List<PricingItemAfterFullReductionDTO> after = new ArrayList<>(items.size());
        for (int index = 0; index < items.size(); index++) {
            PricingItemDTO item = original.get(index);
            long payable = item.getLineAmount() - reductions[index];
            if (payable < 0) {
                throw new BizException(OrderErrorCode.QUOTE_INVALID);
            }
            after.add(new PricingItemAfterFullReductionDTO(item.getHqProductId(), item.getSkuId(), payable));
        }

        List<ApplicableCouponDTO> coupons = marketing.listApplicableCoupons(customerId, storeId, after);
        Long memberCouponId = null;
        long couponAmount = 0;
        long[] discounts = new long[items.size()];
        if (request.getMemberCouponId() != null) {
            CouponQuoteDTO coupon = quoteCoupon(customerId, storeId, request.getMemberCouponId(), after, coupons);
            memberCouponId = coupon.getMemberCouponId();
            couponAmount = coupon.getDiscountAmount();
            discounts = align(original, coupon.getItemDiscounts(), couponAmount);
        }
        OrderPromotionSnapshot promotion = new OrderPromotionSnapshot(reduction.getHits(), reductionAmount,
                memberCouponId, couponAmount);

        List<PricingLine> lines = new ArrayList<>(items.size());
        long beforePoints = 0;
        for (int index = 0; index < items.size(); index++) {
            CheckoutItemBO item = items.get(index);
            if (discounts[index] > after.get(index).getPayableAmount()) {
                throw new BizException(OrderErrorCode.QUOTE_INVALID);
            }
            PricingLine line = new PricingLine(item.getSku().getPrice(), item.getQty(), reductions[index], discounts[index]);
            lines.add(line);
            beforePoints = Math.addExact(beforePoints, line.payableBeforePoints());
        }
        Optional<Long> memberId = members.findMemberId(customerId);
        PointsQuoteDTO maximum = memberId.isPresent()
                ? points.quoteDeduction(memberId.get(), beforePoints, Integer.MAX_VALUE) : new PointsQuoteDTO(0, 0);
        int requested = request.getRequestedPoints() == null ? 0 : request.getRequestedPoints();
        PointsQuoteDTO applied = maximum;
        if (requested == 0) {
            applied = new PointsQuoteDTO(0, 0);
        } else if (requested < maximum.getUsablePoints()) {
            applied = points.quoteDeduction(memberId.orElseThrow(), beforePoints, requested);
        }
        boolean pickup = request.getFulfillmentType() == OrderFulfillmentType.PICKUP;
        long freightAmount = pickup ? 0 : freightAmount(request.getProvinceCode(), items);
        ShopQuote shop = new ShopQuote(lines, reductionAmount, couponAmount, applied.getUsablePoints(),
                applied.getDeductAmount(), pickup, freightAmount);
        OrderPrice price = OrderPricingCalculator.calculate(List.of(shop));
        ShopPrice shopPrice = price.shops().getFirst();
        return new OrderQuoteBO(shopPrice.items(), price.totals(), coupons, maximum,
                promotion.toJson(shopPrice.totals().promotionAmount()));
    }

    private CouponQuoteDTO quoteCoupon(long customerId, long storeId, long couponId,
            List<PricingItemAfterFullReductionDTO> items, List<ApplicableCouponDTO> coupons) {
        ApplicableCouponDTO selected = coupons.stream()
                .filter(coupon -> coupon.getMemberCouponId() == couponId && coupon.isUsable())
                .findFirst().orElseThrow(() -> new BizException(OrderErrorCode.COUPON_NOT_USABLE));
        try {
            CouponQuoteDTO quote = marketing.quoteCoupon(customerId, storeId, couponId, items);
            if (quote == null || quote.getMemberCouponId() != couponId
                    || quote.getDiscountAmount() != selected.getEstimatedDiscountAmount()) {
                throw new BizException(OrderErrorCode.QUOTE_INVALID);
            }
            return quote;
        } catch (BizException failure) {
            if (failure.errorCode() == MarketingErrorCode.COUPON_NOT_USABLE
                    || failure.errorCode() == MarketingErrorCode.MEMBER_COUPON_NOT_FOUND
                    || failure.errorCode() == MarketingErrorCode.COUPON_TEMPLATE_NOT_FOUND) {
                throw BizException.withCause(OrderErrorCode.COUPON_NOT_USABLE, failure);
            }
            throw failure;
        }
    }

    private long[] align(List<PricingItemDTO> items, List<LineDiscountDTO> shares, long total) {
        if (shares == null || shares.size() != items.size() || total < 0) {
            throw new BizException(OrderErrorCode.QUOTE_INVALID);
        }
        boolean[] seen = new boolean[items.size()];
        long[] amounts = new long[items.size()];
        long remaining = total;
        for (LineDiscountDTO share : shares) {
            int index = share == null ? -1 : share.getItemIndex();
            if (index < 0 || index >= items.size() || seen[index]) {
                throw new BizException(OrderErrorCode.QUOTE_INVALID);
            }
            PricingItemDTO item = items.get(index);
            if (share.getSkuId() != item.getSkuId() || share.getHqProductId() != item.getHqProductId()
                    || share.getDiscountAmount() < 0 || share.getDiscountAmount() > remaining) {
                throw new BizException(OrderErrorCode.QUOTE_INVALID);
            }
            seen[index] = true;
            amounts[index] = share.getDiscountAmount();
            remaining -= amounts[index];
        }
        if (remaining != 0) {
            throw new BizException(OrderErrorCode.QUOTE_INVALID);
        }
        return amounts;
    }

    private long freightAmount(String provinceCode, List<CheckoutItemBO> items) {
        List<FreightLine> lines = items.stream().map(item -> {
            SellableSku sku = item.getSku();
            if (sku.getFreightTemplateId() == null) {
                throw new BizException(OrderErrorCode.PRODUCT_UNAVAILABLE);
            }
            return new FreightLine(sku.getFreightTemplateId(), item.getQty(), sku.getWeightGrams(), item.goodsAmount());
        }).toList();
        FreightQuote quote = freight.calculate(new FreightRequest(provinceCode, lines));
        if (!quote.deliverable()) {
            throw new BizException(OrderErrorCode.DELIVERY_UNAVAILABLE);
        }
        return quote.freightAmount();
    }
}
