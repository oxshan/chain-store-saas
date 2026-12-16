package com.chainstore.order.service;

import com.chainstore.order.bo.CheckoutItemBO;

public interface CheckoutItemSnapshotService {
    long getOrCreate(CheckoutItemBO item);
}
