package com.chainstore.order.service.impl;

import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.service.CheckoutItemSnapshotService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CheckoutItemSnapshotServiceImpl implements CheckoutItemSnapshotService {

    private final ItemSnapshotStore store;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public long getOrCreate(CheckoutItemBO item) {
        return store.getOrCreate(CheckoutItemSnapshotConvert.toSnapshot(item));
    }
}
