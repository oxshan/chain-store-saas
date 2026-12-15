package com.chainstore.fulfillment.service.impl;

import com.chainstore.fulfillment.mapper.ShopSetupFreightMapper;
import com.chainstore.platform.api.ShopSetupFreightProvider;
import org.springframework.stereotype.Service;

/** 为开店初始化引导提供运费模板计数。 */
@Service
public class ShopSetupFreightProviderImpl implements ShopSetupFreightProvider {

    private final ShopSetupFreightMapper freightMapper;

    public ShopSetupFreightProviderImpl(ShopSetupFreightMapper freightMapper) {
        this.freightMapper = freightMapper;
    }

    @Override
    public int countFreightTemplates() {
        return freightMapper.countActiveTemplates();
    }
}
