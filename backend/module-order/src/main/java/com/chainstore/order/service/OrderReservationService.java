package com.chainstore.order.service;

import com.chainstore.order.bo.OrderReservationBO;

public interface OrderReservationService {

    void reserve(OrderReservationBO reservation);
}
