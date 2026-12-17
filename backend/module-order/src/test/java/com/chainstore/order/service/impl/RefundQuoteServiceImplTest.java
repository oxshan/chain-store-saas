package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.enums.AfterSaleType.REFUND_ONLY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.order.bo.AfterSaleAvailabilityBO;
import com.chainstore.order.bo.AfterSaleEligibilityBO;
import com.chainstore.order.bo.AfterSaleProgressBO;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.bo.RefundQuoteLineBO;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.AfterSaleEligibilityService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RefundQuoteServiceImplTest {

    private final AfterSaleEligibilityService eligibility = mock(AfterSaleEligibilityService.class);
    private final OrderMapper orders = mock(OrderMapper.class);
    private final RefundQuoteServiceImpl service = new RefundQuoteServiceImpl(eligibility, orders);
    private final RefundShare original = new RefundShare(3, 100L, 23L, 12L, 11L, 8, 17L, 5);
    private final RefundShare free = new RefundShare(1, 0L, 19L, 9L, 10L, 4, 6L, 1);

    @ParameterizedTest
    @CsvSource({"0,false,33,2", "1,false,33,3", "2,false,34,3", "2,true,34,3"})
    void matchesFullAllocationIncludingDiscountsAndEarnedPoints(int count, boolean pending, long cash, int points) {
        var prior = original.cumulative(count);
        var held = free.cumulative(pending ? 1 : 0);
        var request = pending ? List.of(new RefundRequestLine(3L, 1))
                : List.of(new RefundRequestLine(4L, 1), new RefundRequestLine(3L, 1));
        var snapshot = new RefundShop(new RefundLimit(2L, 109L, prior.payAmount(), 0L), 1L, 4, 9L, 0L, 0L,
                List.of(new RefundItem(2L, 3L, original, prior, original.cumulative(0)),
                        new RefundItem(2L, 4L, free, free.cumulative(0), held)));
        var expected = RefundAllocationCalculator.calculate(snapshot,
                new RefundLimit(1L, 109L, prior.payAmount(), 0L), request);
        var selection = request.stream().map(line -> new AfterSaleSelectionBO(line.itemOrderId(), 1)).toList();
        prepare(selection, count, prior.payAmount(), prior.pointsUsed(), held);
        var quote = service.quote(2, 7, REFUND_ONLY, selection);
        assertThat(quote.getItems()).extracting(RefundQuoteLineBO::getItemOrderId)
                .containsExactlyElementsOf(request.stream().map(RefundRequestLine::itemOrderId).toList());
        for (var line : quote.getItems()) {
            var share = expected.items().get(line.getItemOrderId());
            assertThat(line.getRefundAmount()).isEqualTo(share.payAmount());
            assertThat(line.getRefundPoints()).isEqualTo(share.pointsUsed());
        }
        assertThat(quote.getItems().getLast()).isEqualTo(new RefundQuoteLineBO(3L, 3 - count, 1, cash, points));
        assertThat(quote.getRefundPoints()).isEqualTo(points + (pending ? 0 : 4));
        assertThat(quote.getFreightAmount()).isEqualTo(expected.freightAmount()).isEqualTo(
                count == 2 && !pending ? 9L : 0L);
        assertThat(quote.getRefundAmount()).isEqualTo(expected.refundAmount());
    }

    @Test
    void subtractsActualHistoryAndRejectsNegativeDifferences() {
        var selection = List.of(new AfterSaleSelectionBO(3L, 1));
        prepare(selection, 1, 32, 1, free.cumulative(0));
        assertThat(service.quote(2, 7, REFUND_ONLY, selection).getItems())
                .containsExactly(new RefundQuoteLineBO(3L, 2, 1, 34L, 4));
        prepare(selection, 1, 67, 1, free.cumulative(0));
        assertThatThrownBy(() -> service.quote(2, 7, REFUND_ONLY, selection))
                .isInstanceOfSatisfying(BizException.class,
                        error -> assertThat(error.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
    }

    private void prepare(List<AfterSaleSelectionBO> selection, int count, long cash, int points, RefundShare held) {
        var total = new AfterSaleProgressBO(count, cash, points, held.quantity(), 0, held.pointsUsed());
        var review = new AfterSaleReviewBO(total, Map.of(
                3L, new AfterSaleProgressBO(count, cash, points, 0, 0, 0),
                4L, new AfterSaleProgressBO(0, 0, 0, held.quantity(), 0, held.pointsUsed())), 0, 0);
        when(eligibility.check(2, 7, REFUND_ONLY, selection)).thenReturn(new AfterSaleEligibilityBO(review, Map.of(
                3L, new AfterSaleAvailabilityBO(3 - count, 0, false, false),
                4L, new AfterSaleAvailabilityBO(1 - held.quantity(), 0, held.quantity() > 0, false))));
        var shop = new Order();
        shop.setId(2L);
        shop.setLocationId(8L);
        shop.setPayOrderId(1L);
        shop.setQuantity(4);
        shop.setFreightAmount(9L);
        shop.setPayAmount(109L);
        var pay = new Order();
        pay.setId(1L);
        pay.setPayAmount(109L);
        when(orders.selectShopOrderByIdForUpdate(2)).thenReturn(shop);
        when(orders.selectPayOrderByIdForUpdate(1)).thenReturn(pay);
        when(orders.selectItemsByShopIdForUpdate(2, 8)).thenReturn(List.of(item(3, original), item(4, free)));
    }

    private Order item(long id, RefundShare share) {
        var row = new Order();
        row.setId(id);
        row.setParentOrderId(2L);
        row.setQuantity(share.quantity());
        row.setPayAmount(share.payAmount());
        row.setPointsUsed(share.pointsUsed());
        row.setPromotionAmount(share.promotionAmount());
        row.setPointsAmount(share.pointsAmount());
        return row;
    }
}
