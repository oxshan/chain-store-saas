package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.mapper.CartItemMapper;
import com.chainstore.order.model.CartItem;
import com.chainstore.product.api.dto.SellableSku;
import java.util.List;
import org.junit.jupiter.api.Test;

class CartCheckoutServiceImplTest {

    private final CartItemMapper carts = mock(CartItemMapper.class);
    private final CartCheckoutServiceImpl service = new CartCheckoutServiceImpl(carts);
    private final SellableSku sku = SellableSku.builder().hqProductId(11L).hqSkuId(12L).build();
    private final CheckoutItemBO direct = new CheckoutItemBO(null, sku, 2, List.of());
    private final CheckoutItemBO item = new CheckoutItemBO(1L, sku, 2, List.of());

    @Test
    void directPurchaseAndEmptyInputNeverAccessCart() {
        service.consume(5, List.of(direct, direct));
        service.consume(5, List.of());
        verifyNoInteractions(carts);
    }

    @Test
    void duplicateAndMixedSourcesFailBeforeLocking() {
        reject(List.of(item, item));
        reject(List.of(direct, item));
        verifyNoInteractions(carts);
    }

    @Test
    void unexpectedDeleteCountFailsCheckout() {
        CartItem row = new CartItem();
        row.setId(1L);
        row.setHqProductId(11L);
        row.setHqSkuId(12L);
        row.setQty(2);
        row.setOptionsJson("[]");
        when(carts.lockSelectedItems(5, List.of(1L))).thenReturn(List.of(row));
        when(carts.deleteItems(5, List.of(1L))).thenReturn(0);
        reject(List.of(item));
        verify(carts).deleteItems(5, List.of(1L));
    }

    private void reject(List<CheckoutItemBO> items) {
        assertThatThrownBy(() -> service.consume(5, items))
                .isInstanceOf(BizException.class)
                .extracting("errorCode").isEqualTo(OrderErrorCode.CART_ITEM_NOT_FOUND);
    }
}
