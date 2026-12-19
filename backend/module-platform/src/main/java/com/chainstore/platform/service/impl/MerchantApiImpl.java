package com.chainstore.platform.service.impl;

import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.PlanLimits;
import com.chainstore.platform.service.MerchantDirectoryService;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** {@link MerchantApi} 实现。 */
@Service
public class MerchantApiImpl implements MerchantApi {

    private final MerchantDirectoryService directory;

    public MerchantApiImpl(MerchantDirectoryService directory) {
        this.directory = directory;
    }

    @Override
    public MerchantInfo requireOpenShop(String shopCode) {
        return directory.requireOpenShop(shopCode);
    }

    @Override
    public Optional<MerchantInfo> find(long merchantId) {
        return directory.findMerchantInfo(merchantId);
    }

    @Override
    public PlanLimits planLimits(long merchantId) {
        return directory.planLimits(merchantId);
    }
}
