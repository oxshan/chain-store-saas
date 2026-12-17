package com.chainstore.order.service;

import com.chainstore.order.api.event.OrderPaidEvent;

/** 支付成功事件的积分记账。返回原始发放值（含零），缺少原流水的退款或关闭订单须另行核对。 */
public interface OrderPaidPointsService {

    int handleOrderPaid(OrderPaidEvent event);
}
