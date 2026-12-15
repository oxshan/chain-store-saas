package com.chainstore.platform.internal;

import com.chainstore.platform.api.CurrentMerchant;
import com.chainstore.platform.api.MerchantInfoApi;
import org.springframework.stereotype.Service;

/** {@link MerchantInfoApi} 的实现（{@code current()} 与 MerchantSettingApi 的同名方法返回类型不同，所以单独一个类）。 */
@Service
class CurrentMerchantInfo implements MerchantInfoApi {

    private final MerchantDirectory directory;

    CurrentMerchantInfo(MerchantDirectory directory) {
        this.directory = directory;
    }

    @Override
    public CurrentMerchant current() {
        return directory.currentMerchant();
    }
}
