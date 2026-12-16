package com.chainstore.order.bo;

import com.chainstore.product.api.dto.SellableSku;
import java.util.List;
import lombok.Data;

@Data
public class CheckoutItemBO {
    private final Long cartItemId;
    private final SellableSku sku;
    private final int qty;
    private final List<CartOptionBO> options;

    public long goodsAmount() {
        return Math.multiplyExact(sku.getPrice(), qty);
    }
}
