package com.chainstore.platform.service.impl;

import com.chainstore.platform.api.CurrentMerchant;
import com.chainstore.platform.api.MerchantInfoApi;
import com.chainstore.platform.service.MerchantDirectoryService;
import org.springframework.stereotype.Service;

/** {@link MerchantInfoApi} 实现。 */
@Service
public class MerchantInfoApiImpl implements MerchantInfoApi {

    private final MerchantDirectoryService directory;

    public MerchantInfoApiImpl(MerchantDirectoryService directory) {
        this.directory = directory;
    }

    @Override
    public CurrentMerchant current() {
        return directory.currentMerchant();
    }
}
