package com.chainstore.platform.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.api.SubMerchantQueryApi;
import com.chainstore.platform.internal.Merchant;
import com.chainstore.platform.mapper.SubMerchantMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** {@link SubMerchantQueryApi} 默认实现。 */
@Service
@RequiredArgsConstructor
public class SubMerchantQueryApiImpl implements SubMerchantQueryApi {

    private final SubMerchantMapper subMerchantMapper;

    @Override
    public String requireSubMchid(long merchantId) {
        Merchant merchant = subMerchantMapper.selectActiveById(merchantId);
        if (merchant == null) {
            throw new BizException(PlatformErrorCode.MERCHANT_NOT_FOUND);
        }
        return merchant.getWxSubMchid();
    }
}
