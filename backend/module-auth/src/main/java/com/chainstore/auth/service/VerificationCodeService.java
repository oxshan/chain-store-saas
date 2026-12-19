package com.chainstore.auth.service;

import com.chainstore.auth.enums.SmsScene;

/** 短信验证码服务：生成、频控、校验。 */
public interface VerificationCodeService {

    /**
     * 发送验证码。
     *
     * @return 多少秒后可以再次发送
     */
    int send(SmsScene scene, String phone, String clientIp);

    /** 校验验证码；通过后验证码即作废。不存在、已过期、不匹配都返回 false。 */
    boolean verify(SmsScene scene, String phone, String code);
}
