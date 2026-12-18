package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.enums.AfterSaleType.RETURN_REFUND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.bo.RefundQuoteBO;
import com.chainstore.order.bo.RefundQuoteLineBO;
import com.chainstore.order.dto.AfterSalePreviewItemReqDTO;
import com.chainstore.order.dto.AfterSalePreviewItemRspDTO;
import com.chainstore.order.dto.AfterSalePreviewReqDTO;
import com.chainstore.order.dto.AfterSalePreviewRspDTO;
import com.chainstore.order.service.RefundQuoteService;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AfterSalePreviewServiceImplTest {

    private final MerchantApi merchants = mock();
    private final RefundQuoteService quotes = mock();
    private final AfterSalePreviewServiceImpl service = new AfterSalePreviewServiceImpl(merchants, quotes);
    private final AfterSalePreviewReqDTO request = new AfterSalePreviewReqDTO();

    @BeforeEach
    void prepare() {
        MerchantInfo merchant = mock();
        when(merchant.id()).thenReturn(7L);
        when(merchants.requireOpenShop("shop")).thenReturn(merchant);
        var item = new AfterSalePreviewItemReqDTO();
        item.setItemOrderId(12L);
        item.setQuantity(2);
        request.setShopOrderId(11L);
        request.setType("RETURN_REFUND");
        request.setItems(List.of(item));
    }

    @Test
    void quotesInResolvedShopAndPreservesAmounts() {
        when(quotes.quote(11, 9, RETURN_REFUND, List.of(new AfterSaleSelectionBO(12L, 2))))
                .thenAnswer(invocation -> {
                    assertThat(MerchantContext.require()).isEqualTo(7);
                    return new RefundQuoteBO(List.of(new RefundQuoteLineBO(12L, 3, 2, 66L, 5)), 9L, 75L, 5);
                });
        assertThat(service.preview("shop", 9, request)).isEqualTo(new AfterSalePreviewRspDTO(
                List.of(new AfterSalePreviewItemRspDTO(12L, 3, 2, 66L, 5)), 9L, 75L, 5));
        assertThat(MerchantContext.get()).isNull();
    }

    @Test
    void propagatesQuoteFailureAndRestoresPreviousMerchant() {
        var failure = new BizException(ORDER_STATUS_CONFLICT);
        when(quotes.quote(11, 9, RETURN_REFUND, List.of(new AfterSaleSelectionBO(12L, 2)))).thenThrow(failure);
        MerchantContext.runAs(13, () -> {
            assertThatThrownBy(() -> service.preview("shop", 9, request)).isSameAs(failure);
            assertThat(MerchantContext.require()).isEqualTo(13);
        });
    }
}
