package com.chainstore.platform.service.impl;

import com.chainstore.platform.api.MerchantSettingApi;
import com.chainstore.platform.api.MerchantSettings;
import com.chainstore.platform.service.MerchantDirectoryService;
import org.springframework.stereotype.Service;

/** {@link MerchantSettingApi} 实现。 */
@Service
public class MerchantSettingApiImpl implements MerchantSettingApi {

    private final MerchantDirectoryService directory;

    public MerchantSettingApiImpl(MerchantDirectoryService directory) {
        this.directory = directory;
    }

    @Override
    public MerchantSettings current() {
        return directory.currentSettings();
    }

    @Override
    public MerchantSettings currentReadOnly() {
        return directory.currentSettingsReadOnly();
    }
}
