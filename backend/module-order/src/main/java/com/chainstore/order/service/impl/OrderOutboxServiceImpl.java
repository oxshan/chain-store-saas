package com.chainstore.order.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.api.event.OrderPaidEvent;
import com.chainstore.order.api.event.OrderUnpaidTimeoutEvent;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderOutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrderOutboxServiceImpl implements OrderOutboxService {

    private final OrderMapper orders;
    private final MqOutbox outbox;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean registerUnpaidTimeout(long payOrderId) {
        long merchantId = MerchantContext.require();
        Order pay = requirePayOrder(payOrderId);
        if (pay.getStatus() != OrderStatus.CREATED || pay.getPayAmount() <= 0 || pay.getExpiredAt() == null) {
            throw new BizException(OrderErrorCode.ORDER_STATUS_CONFLICT);
        }
        var event = new OrderUnpaidTimeoutEvent(merchantId, payOrderId, pay.getOrderNo(), pay.getExpiredAt());
        String topic = OrderUnpaidTimeoutEvent.TOPIC;
        return outbox.publishAt(topic, null, topic + ":" + pay.getOrderNo(), event, pay.getExpiredAt());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean registerPaid(long payOrderId) {
        long merchantId = MerchantContext.require();
        Order pay = requirePayOrder(payOrderId);
        if (pay.getStatus() != OrderStatus.PAID || pay.getPayTime() == null) {
            throw new BizException(OrderErrorCode.ORDER_STATUS_CONFLICT);
        }
        var event = new OrderPaidEvent(merchantId, payOrderId, pay.getOrderNo(), pay.getPayTime());
        String topic = OrderPaidEvent.TOPIC;
        return outbox.publish(topic, null, topic + ":" + pay.getOrderNo(), event);
    }

    private Order requirePayOrder(long payOrderId) {
        Order pay = orders.selectPayOrderById(payOrderId);
        if (pay == null) {
            throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        return pay;
    }
}
