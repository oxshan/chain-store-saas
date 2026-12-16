package com.chainstore.order.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.convert.CartOptionConvert;
import com.chainstore.order.mapper.CartItemMapper;
import com.chainstore.order.model.CartItem;
import com.chainstore.order.service.CartCheckoutService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CartCheckoutServiceImpl implements CartCheckoutService {

    private final CartItemMapper carts;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void consume(long customerId, List<CheckoutItemBO> items) {
        Map<Long, CheckoutItemBO> expected = new HashMap<>();
        for (CheckoutItemBO item : items) {
            if (item.getCartItemId() != null && expected.put(item.getCartItemId(), item) != null) {
                throw new BizException(OrderErrorCode.CART_ITEM_NOT_FOUND);
            }
        }
        if (expected.isEmpty()) {
            return;
        }
        if (expected.size() != items.size()) {
            throw new BizException(OrderErrorCode.CART_ITEM_NOT_FOUND);
        }
        List<Long> ids = List.copyOf(expected.keySet());
        for (CartItem row : carts.lockSelectedItems(customerId, ids)) {
            CheckoutItemBO item = expected.remove(row.getId());
            if (item == null || row.getQty() != item.getQty()
                    || !row.getHqProductId().equals(item.getSku().getHqProductId())
                    || !row.getHqSkuId().equals(item.getSku().getHqSkuId())
                    || !CartOptionConvert.read(row.getOptionsJson()).equals(item.getOptions())) {
                throw new BizException(OrderErrorCode.CART_ITEM_NOT_FOUND);
            }
        }
        if (!expected.isEmpty() || carts.deleteItems(customerId, ids) != ids.size()) {
            throw new BizException(OrderErrorCode.CART_ITEM_NOT_FOUND);
        }
    }
}
