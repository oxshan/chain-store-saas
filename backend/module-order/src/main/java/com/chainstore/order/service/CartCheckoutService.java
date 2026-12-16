package com.chainstore.order.service;

import com.chainstore.order.bo.CheckoutItemBO;
import java.util.List;

public interface CartCheckoutService {

    /** 仅在正式建单事务内，传入登录顾客 ID 和本次结算行。 */
    void consume(long customerId, List<CheckoutItemBO> items);
}
