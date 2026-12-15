package com.chainstore.auth.internal.customer;

import com.chainstore.auth.api.AuthErrorCode;
import com.chainstore.common.error.BizException;
import com.chainstore.platform.api.ApplicantPhoneVerifier;
import org.springframework.stereotype.Component;

/** 入驻申请人的手机号验证：用同一套验证码规则（{@link VerificationCodeService}），场景独立，登录验证码不能拿来查申请。 */
@Component
class ApplicantPhoneVerifierImpl implements ApplicantPhoneVerifier {

    private final VerificationCodeService codes;

    ApplicantPhoneVerifierImpl(VerificationCodeService codes) {
        this.codes = codes;
    }

    @Override
    public int sendCode(String phone, String clientIp) {
        return codes.send(SmsScene.MERCHANT_APPLICATION, phone, clientIp);
    }

    @Override
    public void verify(String phone, String code) {
        if (!codes.verify(SmsScene.MERCHANT_APPLICATION, phone, code)) {
            throw new BizException(AuthErrorCode.SMS_CODE_INVALID);
        }
    }
}
