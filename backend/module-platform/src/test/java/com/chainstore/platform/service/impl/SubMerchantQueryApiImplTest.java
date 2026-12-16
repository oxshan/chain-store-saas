package com.chainstore.platform.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.internal.Merchant;
import com.chainstore.platform.mapper.SubMerchantMapper;
import org.junit.jupiter.api.Test;

class SubMerchantQueryApiImplTest {

    private final SubMerchantMapper mapper = mock(SubMerchantMapper.class);
    private final SubMerchantQueryApiImpl api = new SubMerchantQueryApiImpl(mapper);

    @Test
    void returnsSubMchidForActiveMerchant() {
        Merchant merchant = new Merchant();
        merchant.setId(1001L);
        merchant.setWxSubMchid("1900000109");
        when(mapper.selectActiveById(1001L)).thenReturn(merchant);

        assertThat(api.requireSubMchid(1001L)).isEqualTo("1900000109");
    }

    @Test
    void returnsNullWhenMerchantHasNoSubMchidConfigured() {
        Merchant merchant = new Merchant();
        merchant.setId(1002L);
        merchant.setWxSubMchid(null);
        when(mapper.selectActiveById(1002L)).thenReturn(merchant);

        assertThat(api.requireSubMchid(1002L)).isNull();
    }

    @Test
    void throwsMerchantNotFoundWhenMissingOrDeleted() {
        when(mapper.selectActiveById(9999L)).thenReturn(null);

        assertThatThrownBy(() -> api.requireSubMchid(9999L))
                .isInstanceOfSatisfying(BizException.class,
                        ex -> assertThat(ex.errorCode()).isEqualTo(PlatformErrorCode.MERCHANT_NOT_FOUND));
    }
}
