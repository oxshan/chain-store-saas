package com.chainstore.order.service;

import com.chainstore.order.api.event.OrderPaidEvent;

/**
 * 订单支付成功后的履约编排服务（消费 {@code order-paid} 事件）。
 *
 * <p>对自提店铺单幂等生成 12 位核销码，并同事务登记待自提短信及取货前 1 小时提醒短信。
 */
public interface OrderPaidFulfillmentService {

    /**
     * 处理订单支付成功事件。
     *
     * @param event 支付成功事件
     */
    void handleOrderPaid(OrderPaidEvent event);
}
