package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class OrderPricingCalculatorTest {

    @Test
    void keepsQuotedDiscountsAndAllocatesPointsOnPostCouponAmountsBeforeAddingFreight() {
        ShopQuote express = new ShopQuote(List.of(
                new PricingLine(500L, 2, 200L, 100L),
                new PricingLine(600L, 1, 0L, 300L)),
                200L, 400L, 503, 251L, false, 150L);
        ShopQuote pickup = new ShopQuote(List.of(new PricingLine(100L, 3, 100L, 0L)),
                100L, 0L, 10, 20L, true, 999L);

        OrderPrice order = OrderPricingCalculator.calculate(List.of(express, pickup));

        assertThat(order).isEqualTo(OrderPricingCalculator.calculate(List.of(express, pickup)));
        assertThat(order.shops().getFirst().items()).containsExactly(
                new PricingAmounts(2, 1000L, 200L, 100L, 352, 175L, 0L, 525L),
                new PricingAmounts(1, 600L, 0L, 300L, 151, 76L, 0L, 224L));
        assertThat(order.shops().getFirst().totals())
                .isEqualTo(new PricingAmounts(3, 1600L, 200L, 400L, 503, 251L, 150L, 899L));
        assertThat(order.shops().getLast().totals())
                .isEqualTo(new PricingAmounts(3, 300L, 100L, 0L, 10, 20L, 0L, 180L));
        assertThat(order.totals()).isEqualTo(new PricingAmounts(6, 1900L, 300L, 400L, 513, 271L, 150L, 1079L));
        assertThat(order.totals().promotionAmount()).isEqualTo(700L);
    }

    @Test
    void zeroPayableItemsNeverAbsorbPointsAndFreightRemainsPayable() {
        List<PricingLine> items = List.of(line(0), new PricingLine(10L, 1, 10L, 0L),
                new PricingLine(5L, 1, 2L, 3L));
        ShopQuote quote = new ShopQuote(items, 12L, 3L, 0, 0L, false, 8L);
        ShopPrice shop = calculate(quote);
        assertThat(shop.items()).extracting(PricingAmounts::payAmount).containsExactly(0L, 0L, 0L);
        assertThat(shop.totals().payAmount()).isEqualTo(8L);
        assertThat(calculate(new ShopQuote(items, 12L, 3L, 0, 0L, true, 8L)).totals().payAmount()).isZero();
        assertThatIllegalArgumentException().isThrownBy(() ->
                calculate(new ShopQuote(items, 12L, 3L, 1, 1L, false, 8L)));
    }

    @Test
    void lastPositiveLineReceivesRemaindersEvenWhenFollowedByFullyDiscountedItems() {
        ShopQuote quote = new ShopQuote(List.of(line(3), line(0), line(3), line(3),
                new PricingLine(8L, 1, 0L, 8L)), 0L, 8L, 13, 5L, false, 0L);
        ShopPrice shop = calculate(quote);
        assertThat(shop.items()).extracting(PricingAmounts::pointsAmount).containsExactly(1L, 0L, 1L, 3L, 0L);
        assertThat(shop.items()).extracting(PricingAmounts::pointsUsed).containsExactly(4, 0, 4, 5, 0);
        assertThat(shop.items()).extracting(PricingAmounts::payAmount).containsExactly(2L, 0L, 2L, 0L, 0L);
    }

    @Test
    void carriesExcessRemainderBackWhenTheLastCentCannotAbsorbIt() {
        List<PricingLine> items = List.of(line(1), line(1), line(1), line(1), line(0));
        ShopPrice partial = calculate(new ShopQuote(items, 0L, 0L, 3, 3L, true, 0L));
        assertThat(partial.items()).extracting(PricingAmounts::pointsAmount).containsExactly(0L, 1L, 1L, 1L, 0L);
        assertThat(partial.items()).extracting(PricingAmounts::pointsUsed).containsExactly(0, 1, 1, 1, 0);
        assertThat(partial.totals().payAmount()).isOne();
        ShopPrice full = calculate(new ShopQuote(items, 0L, 0L, 4, 4L, true, 0L));
        assertThat(full.totals().payAmount()).isZero();
        assertThat(full.items()).extracting(PricingAmounts::payAmount).containsOnly(0L);
    }

    @Test
    void conservesEverySmallThreeLineCombinationAndEveryPossibleDeduction() {
        for (int first = 0; first <= 5; first++) {
            for (int second = 0; second <= 5; second++) {
                for (int third = 0; third <= 5; third++) {
                    int goods = first + second + third;
                    List<PricingLine> items = List.of(line(first), line(second), line(third));
                    for (int amount = 0; amount <= goods; amount++) {
                        ShopQuote quote = new ShopQuote(items, 0L, 0L, amount * 2, (long) amount, false, 5L);
                        OrderPrice order = OrderPricingCalculator.calculate(List.of(quote));
                        ShopPrice shop = order.shops().getFirst();
                        assertThat(shop.totals()).isEqualTo(order.totals());
                        assertThat(shop.totals()).isEqualTo(new PricingAmounts(
                                3, (long) goods, 0L, 0L, amount * 2, (long) amount, 5L, goods - amount + 5L));
                        for (PricingAmounts item : shop.items()) {
                            assertThat(item.pointsAmount()).isBetween(0L, item.goodsAmount());
                            assertThat(item.pointsUsed()).isNotNegative();
                            assertThat(item.payAmount()).isEqualTo(
                                    item.goodsAmount() - item.promotionAmount() - item.pointsAmount());
                        }
                    }
                }
            }
        }
    }

    @Test
    void rejectsExcessiveOrInconsistentQuotesEvenWhenCombinedPromotionMatches() {
        assertThatIllegalArgumentException().isThrownBy(() -> new PricingLine(9L, 1, 10L, 0L));
        assertThatIllegalArgumentException().isThrownBy(() -> new PricingLine(9L, 1, 5L, 5L));
        List<PricingLine> items = List.of(new PricingLine(10L, 1, 2L, 3L));
        assertThatIllegalArgumentException().isThrownBy(() ->
                calculate(new ShopQuote(items, 3L, 2L, 0, 0L, false, 0L)));
        assertThatIllegalArgumentException().isThrownBy(() ->
                calculate(new ShopQuote(items, 2L, 4L, 0, 0L, false, 0L)));
        assertThatIllegalArgumentException().isThrownBy(() ->
                calculate(new ShopQuote(items, 2L, 3L, 1, 6L, false, 100L)));
        ShopQuote coupon = new ShopQuote(items, 2L, 3L, 0, 0L, false, 0L);
        assertThatIllegalArgumentException().isThrownBy(() -> OrderPricingCalculator.calculate(List.of(coupon, coupon)));
    }

    @Test
    void rejectsEmptyOrdersInvalidQuantitiesAndNegativeAmounts() {
        assertThatIllegalArgumentException().isThrownBy(() -> OrderPricingCalculator.calculate(List.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new ShopQuote(List.of(), 0L, 0L, 0, 0L, true, 0L));
        assertThatIllegalArgumentException().isThrownBy(() -> line(-1));
        assertThatIllegalArgumentException().isThrownBy(() -> new PricingLine(1L, 0, 0L, 0L));
        assertThatIllegalArgumentException().isThrownBy(() -> new PricingLine(1L, 1, -1L, 0L));
        assertThatIllegalArgumentException().isThrownBy(() -> new PricingLine(1L, 1, 0L, -1L));
        List<PricingLine> items = List.of(line(1));
        assertThatIllegalArgumentException().isThrownBy(() -> new ShopQuote(items, 0L, 0L, 1, 0L, true, 0L));
        assertThatIllegalArgumentException().isThrownBy(() -> new ShopQuote(items, 0L, 0L, 0, 1L, true, 0L));
        assertThatIllegalArgumentException().isThrownBy(() -> new ShopQuote(items, 0L, 0L, -1, -1L, true, 0L));
        assertThatIllegalArgumentException().isThrownBy(() -> new ShopQuote(items, 0L, 0L, 0, 0L, false, -1L));
    }

    @Test
    void requiresCompleteQuotesAndKeepsLineOrderIndependentOfCallerChanges() {
        assertThatNullPointerException().isThrownBy(() -> new PricingLine(null, 1, 0L, 0L));
        assertThatNullPointerException().isThrownBy(() -> new ShopQuote(null, 0L, 0L, 0, 0L, true, 0L));
        List<PricingLine> items = new ArrayList<>(List.of(line(1), line(2)));
        ShopQuote quote = new ShopQuote(items, 0L, 0L, 0, 0L, true, 0L);
        items.clear();
        assertThat(calculate(quote).items()).extracting(PricingAmounts::payAmount).containsExactly(1L, 2L);
    }

    @Test
    void intermediateProductsMayExceedLongWhenTheResultFits() {
        ShopQuote quote = new ShopQuote(List.of(line(Long.MAX_VALUE - 1), line(1)),
                0L, 0L, Integer.MAX_VALUE, 3L, false, 0L);
        ShopPrice shop = calculate(quote);
        assertThat(shop.items()).extracting(PricingAmounts::pointsAmount).containsExactly(2L, 1L);
        assertThat(shop.items()).extracting(PricingAmounts::pointsUsed).containsExactly(Integer.MAX_VALUE - 1, 1);
        assertThat(shop.totals().payAmount()).isEqualTo(Long.MAX_VALUE - 3);
    }

    @Test
    void rejectsOverflowAtLineShopAndPaymentLevels() {
        assertThatThrownBy(() -> new PricingLine(Long.MAX_VALUE, 2, 0L, 0L)).isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> calculate(new ShopQuote(List.of(line(Long.MAX_VALUE), line(1)),
                0L, 0L, 0, 0L, true, 0L))).isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> calculate(new ShopQuote(List.of(line(Long.MAX_VALUE)),
                0L, 0L, 0, 0L, false, 1L))).isInstanceOf(ArithmeticException.class);
        ShopQuote maximum = new ShopQuote(List.of(line(Long.MAX_VALUE)), 0L, 0L, 0, 0L, true, 0L);
        assertThatThrownBy(() -> OrderPricingCalculator.calculate(List.of(maximum, maximum)))
                .isInstanceOf(ArithmeticException.class);
        ShopQuote many = new ShopQuote(List.of(new PricingLine(0L, Integer.MAX_VALUE, 0L, 0L)),
                0L, 0L, 0, 0L, true, 0L);
        assertThatThrownBy(() -> OrderPricingCalculator.calculate(List.of(many, many)))
                .isInstanceOf(ArithmeticException.class);
        ShopQuote points = new ShopQuote(List.of(line(1)), 0L, 0L, Integer.MAX_VALUE, 1L, true, 0L);
        assertThatThrownBy(() -> OrderPricingCalculator.calculate(List.of(points, points)))
                .isInstanceOf(ArithmeticException.class);
    }

    private static ShopPrice calculate(ShopQuote quote) {
        return OrderPricingCalculator.calculate(List.of(quote)).shops().getFirst();
    }

    private static PricingLine line(long price) {
        return new PricingLine(price, 1, 0L, 0L);
    }
}
