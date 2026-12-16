package com.chainstore.order.service;

import com.chainstore.order.bo.OrderCreationBO;

public interface OrderCreationWriterService {

    void write(OrderCreationBO creation);
}
