package com.chainstore.fulfillment.internal.freight;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.fulfillment.api.FreightApi.FreightGroupQuote;
import com.chainstore.fulfillment.api.FreightApi.FreightLine;
import com.chainstore.fulfillment.api.FreightApi.FreightQuote;
import com.chainstore.fulfillment.api.FreightApi.FreightRequest;
import com.chainstore.fulfillment.api.FreightChargeType;
import com.chainstore.fulfillment.internal.freight.FreightCalculator.GroupResult;
import com.chainstore.fulfillment.internal.freight.FreightCalculator.Rule;
import com.chainstore.fulfillment.internal.freight.FreightCalculator.Template;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class FreightCalculatorTest {

    static final String ZHEJIANG = "330000";
    static final String XINJIANG = "650000";
    static final String TIBET = "540000";
    static final String HAINAN = "460000";

    /** 默认：首 1 件 10 元，每续 1 件 5 元 */
    static Rule defaultRule(int first, long firstFee, int additional, long additionalFee) {
        return new Rule(Set.of(), true, first, firstFee, additional, additionalFee, true);
    }

    static Rule regionRule(Set<String> regions, int first, long firstFee, int additional, long additionalFee) {
        return new Rule(regions, false, first, firstFee, additional, additionalFee, true);
    }

    static Rule undeliverable(Set<String> regions) {
        return new Rule(regions, false, 0, 0, 0, 0, false);
    }

    static Template template(long id, FreightChargeType type, long threshold, Rule... rules) {
        return new Template(id, type, threshold, List.of(rules));
    }

    @Nested
    class ByPiece {

        final Template t = template(1, FreightChargeType.BY_PIECE, 0, defaultRule(1, 1000, 1, 500));

        @Test
        void withinFirstUnitPaysOnlyFirstFee() {
            assertThat(FreightCalculator.group(t, ZHEJIANG, 1, 0, 9900).freightAmount()).isEqualTo(1000);
        }

        @Test
        void eachAdditionalPieceAddsAdditionalFee() {
            assertThat(FreightCalculator.group(t, ZHEJIANG, 2, 0, 0).freightAmount()).isEqualTo(1500);
            assertThat(FreightCalculator.group(t, ZHEJIANG, 5, 0, 0).freightAmount()).isEqualTo(3000);
        }

        @Test
        void partialAdditionalStepIsRoundedUp() {
            // 首 2 件 8.00 元，每续 3 件 2.50 元
            Template t2 = template(1, FreightChargeType.BY_PIECE, 0, defaultRule(2, 800, 3, 250));
            assertThat(FreightCalculator.group(t2, ZHEJIANG, 2, 0, 0).freightAmount()).isEqualTo(800);
            assertThat(FreightCalculator.group(t2, ZHEJIANG, 3, 0, 0).freightAmount()).isEqualTo(1050); // 超 1 件 → 1 次续费
            assertThat(FreightCalculator.group(t2, ZHEJIANG, 5, 0, 0).freightAmount()).isEqualTo(1050); // 超 3 件 → 1 次
            assertThat(FreightCalculator.group(t2, ZHEJIANG, 6, 0, 0).freightAmount()).isEqualTo(1300); // 超 4 件 → 2 次
        }

        @Test
        void weightIsIgnored() {
            assertThat(FreightCalculator.group(t, ZHEJIANG, 1, 50_000, 0).freightAmount()).isEqualTo(1000);
        }

        @Test
        void zeroFeesAreAllowed() {
            Template free = template(1, FreightChargeType.BY_PIECE, 0, defaultRule(1, 0, 1, 0));
            GroupResult result = FreightCalculator.group(free, ZHEJIANG, 10, 0, 0);
            assertThat(result.freightAmount()).isZero();
            assertThat(result.freeShipping()).as("规则本身收 0 元不算满额包邮").isFalse();
        }
    }

    @Nested
    class ByWeight {

        /** 首重 1000 克 12.00 元，每续 500 克 3.00 元 */
        final Template t = template(1, FreightChargeType.BY_WEIGHT, 0, defaultRule(1000, 1200, 500, 300));

        @Test
        void withinFirstWeightPaysFirstFee() {
            assertThat(FreightCalculator.group(t, ZHEJIANG, 3, 1000, 0).freightAmount()).isEqualTo(1200);
            assertThat(FreightCalculator.group(t, ZHEJIANG, 1, 0, 0).freightAmount()).as("0 克也收首重").isEqualTo(1200);
        }

        @Test
        void additionalWeightIsRoundedUpPerStep() {
            assertThat(FreightCalculator.group(t, ZHEJIANG, 1, 1001, 0).freightAmount()).isEqualTo(1500);
            assertThat(FreightCalculator.group(t, ZHEJIANG, 1, 1500, 0).freightAmount()).isEqualTo(1500);
            assertThat(FreightCalculator.group(t, ZHEJIANG, 1, 1501, 0).freightAmount()).isEqualTo(1800);
            assertThat(FreightCalculator.group(t, ZHEJIANG, 1, 3200, 0).freightAmount()).isEqualTo(2700); // 超 2200 克 → 5 次续重：12 + 3×5
        }

        @Test
        void quantityIsIgnoredAndLineWeightIsQuantityTimesUnitWeight() {
            // 3 件 × 400 克 = 1200 克 → 超 200 克 → 1 次续重
            FreightQuote quote = FreightCalculator.quote(ZHEJIANG, List.of(new FreightLine(1, 3, 400, 0)), Map.of(1L, t));
            assertThat(quote.freightAmount()).isEqualTo(1500);
        }
    }

    @Nested
    class FreeShipping {

        final Template t = template(1, FreightChargeType.BY_PIECE, 9900, defaultRule(1, 1000, 1, 500));

        @Test
        void reachingTheThresholdMakesTheGroupFree() {
            GroupResult result = FreightCalculator.group(t, ZHEJIANG, 3, 0, 9900);
            assertThat(result.freightAmount()).isZero();
            assertThat(result.freeShipping()).isTrue();
        }

        @Test
        void oneCentBelowTheThresholdIsCharged() {
            GroupResult result = FreightCalculator.group(t, ZHEJIANG, 3, 0, 9899);
            assertThat(result.freightAmount()).isEqualTo(2000);
            assertThat(result.freeShipping()).isFalse();
        }

        @Test
        void zeroThresholdMeansNoFreeShipping() {
            Template noFree = template(1, FreightChargeType.BY_PIECE, 0, defaultRule(1, 1000, 1, 500));
            assertThat(FreightCalculator.group(noFree, ZHEJIANG, 1, 0, 0).freightAmount()).isEqualTo(1000);
            assertThat(FreightCalculator.group(noFree, ZHEJIANG, 1, 0, 0).freeShipping()).isFalse();
        }

        @Test
        void thresholdIsComparedWithTheGroupTotalNotSingleLines() {
            FreightQuote quote = FreightCalculator.quote(ZHEJIANG,
                    List.of(new FreightLine(1, 1, 0, 5000), new FreightLine(1, 1, 0, 4900)), Map.of(1L, t));
            assertThat(quote.freightAmount()).isZero();
            assertThat(quote.groups().getFirst().freeShipping()).isTrue();
        }

        @Test
        void undeliverableRegionIsNotRescuedByFreeShipping() {
            Template withBan = template(1, FreightChargeType.BY_PIECE, 100, defaultRule(1, 1000, 1, 500), undeliverable(Set.of(TIBET)));
            GroupResult result = FreightCalculator.group(withBan, TIBET, 1, 0, 1_000_000);
            assertThat(result.deliverable()).isFalse();
            assertThat(result.freeShipping()).isFalse();
            assertThat(result.freightAmount()).isZero();
        }
    }

    @Nested
    class RuleMatching {

        final Template t = template(1, FreightChargeType.BY_PIECE, 0,
                defaultRule(1, 1000, 1, 500),
                regionRule(Set.of(XINJIANG, TIBET), 1, 2000, 1, 1000),
                regionRule(Set.of(HAINAN), 2, 800, 2, 300));

        @Test
        void provinceWithoutASpecificRuleUsesTheDefault() {
            GroupResult result = FreightCalculator.group(t, ZHEJIANG, 2, 0, 0);
            assertThat(result.matched().isDefault()).isTrue();
            assertThat(result.freightAmount()).isEqualTo(1500);
        }

        @Test
        void specificProvinceRuleWinsOverTheDefault() {
            GroupResult xinjiang = FreightCalculator.group(t, XINJIANG, 2, 0, 0);
            assertThat(xinjiang.matched().isDefault()).isFalse();
            assertThat(xinjiang.freightAmount()).isEqualTo(3000);
            assertThat(FreightCalculator.group(t, HAINAN, 3, 0, 0).freightAmount()).isEqualTo(1100);
        }

        @Test
        void specificRuleWinsEvenWhenListedAfterTheDefault() {
            Template reordered = template(1, FreightChargeType.BY_PIECE, 0,
                    regionRule(Set.of(HAINAN), 1, 100, 1, 100), defaultRule(1, 1000, 1, 500));
            assertThat(FreightCalculator.group(reordered, HAINAN, 1, 0, 0).freightAmount()).isEqualTo(100);
        }
    }

    @Nested
    class Undeliverable {

        final Template t = template(1, FreightChargeType.BY_PIECE, 0, defaultRule(1, 1000, 1, 500), undeliverable(Set.of(TIBET, XINJIANG)));

        @Test
        void undeliverableRegionReturnsTheLinesAndNoFee() {
            FreightQuote quote = FreightCalculator.quote(TIBET,
                    List.of(new FreightLine(1, 1, 0, 100), new FreightLine(1, 2, 0, 100)), Map.of(1L, t));
            assertThat(quote.deliverable()).isFalse();
            assertThat(quote.undeliverableLineIndexes()).containsExactly(0, 1);
            assertThat(quote.freightAmount()).isZero();
        }

        @Test
        void otherProvincesAreStillDeliverable() {
            FreightQuote quote = FreightCalculator.quote(ZHEJIANG, List.of(new FreightLine(1, 1, 0, 100)), Map.of(1L, t));
            assertThat(quote.deliverable()).isTrue();
            assertThat(quote.undeliverableLineIndexes()).isEmpty();
            assertThat(quote.freightAmount()).isEqualTo(1000);
        }

        @Test
        void undeliverableDefaultMeansOnlyListedProvincesAreServed() {
            Template local = template(1, FreightChargeType.BY_PIECE, 0,
                    new Rule(Set.of(), true, 0, 0, 0, 0, false), regionRule(Set.of(ZHEJIANG), 1, 600, 1, 0));
            assertThat(FreightCalculator.group(local, ZHEJIANG, 3, 0, 0).freightAmount()).isEqualTo(600);
            assertThat(FreightCalculator.group(local, HAINAN, 1, 0, 0).deliverable()).isFalse();
        }
    }

    @Nested
    class MultipleTemplates {

        final Template piece = template(1, FreightChargeType.BY_PIECE, 0, defaultRule(1, 1000, 1, 500));
        final Template weight = template(2, FreightChargeType.BY_WEIGHT, 0, defaultRule(1000, 1200, 1000, 400),
                undeliverable(Set.of(TIBET)));

        @Test
        void groupFeesAreSummed() {
            // 模板 1：第 0、2 行共 3 件 → 10 + 5×2 = 20.00；模板 2：第 1 行 2 × 800 克 = 1600 克 → 12 + 4 = 16.00
            List<FreightLine> lines = List.of(new FreightLine(1, 1, 0, 1000), new FreightLine(2, 2, 800, 2000),
                    new FreightLine(1, 2, 0, 3000));
            FreightQuote quote = FreightCalculator.quote(ZHEJIANG, lines, Map.of(1L, piece, 2L, weight));
            assertThat(quote.freightAmount()).isEqualTo(3600);
            assertThat(quote.deliverable()).isTrue();
            assertThat(quote.groups()).containsExactly(
                    new FreightGroupQuote(1, List.of(0, 2), true, false, 2000),
                    new FreightGroupQuote(2, List.of(1), true, false, 1600));
        }

        @Test
        void oneUndeliverableGroupOnlyReportsItsOwnLines() {
            List<FreightLine> lines = List.of(new FreightLine(1, 1, 0, 1000), new FreightLine(2, 1, 500, 2000));
            FreightQuote quote = FreightCalculator.quote(TIBET, lines, Map.of(1L, piece, 2L, weight));
            assertThat(quote.deliverable()).isFalse();
            assertThat(quote.undeliverableLineIndexes()).containsExactly(1);
            assertThat(quote.freightAmount()).as("只计可配送的组").isEqualTo(1000);
        }

        @Test
        void freeShippingIsPerTemplate() {
            Template freeOver100 = template(1, FreightChargeType.BY_PIECE, 10000, defaultRule(1, 1000, 1, 500));
            List<FreightLine> lines = List.of(new FreightLine(1, 1, 0, 6000), new FreightLine(2, 1, 1000, 6000));
            FreightQuote quote = FreightCalculator.quote(ZHEJIANG, lines, Map.of(1L, freeOver100, 2L, weight));
            // 模板 1 只有 60 元，不满 100 元；两组金额加起来满 100 也不算
            assertThat(quote.freightAmount()).isEqualTo(1000 + 1200);
        }
    }

    @Nested
    class Guards {

        @Test
        void overflowFailsInsteadOfWrappingAround() {
            Rule huge = defaultRule(1, Long.MAX_VALUE, 1, Long.MAX_VALUE);
            assertThatThrownBy(() -> huge.fee(3)).isInstanceOf(ArithmeticException.class);
        }

        @Test
        void requestRecordsRejectInvalidInput() {
            assertThatThrownBy(() -> new FreightLine(1, 0, 0, 0)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new FreightLine(1, 1, -1, 0)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new FreightLine(1, 1, 0, -1)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new FreightRequest(ZHEJIANG, List.of())).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new FreightRequest(null, List.of(new FreightLine(1, 1, 0, 0))))
                    .isInstanceOf(NullPointerException.class);
        }

        @Test
        void missingTemplateIsAProgrammingError() {
            assertThatThrownBy(() -> FreightCalculator.quote(ZHEJIANG, List.of(new FreightLine(9, 1, 0, 0)), Map.of()))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
