package com.chainstore.platform.api;

/**
 * 入驻申请人的手机号验证（短信验证码）。由账号模块实现，复用它的验证码规则：
 * 6 位、5 分钟有效、同一手机号 60 秒 1 次、每天 10 次（PRD M7b）。
 */
public interface ApplicantPhoneVerifier {

    /**
     * 发送验证码。
     *
     * @return 多少秒后可以再次发送
     * @throws com.chainstore.common.error.BizException 超频或短信通道失败（账号模块的错误码）
     */
    int sendCode(String phone, String clientIp);

    /**
     * 校验验证码；通过后验证码即作废。
     *
     * @throws com.chainstore.common.error.BizException 验证码不存在、已过期或不匹配（账号模块的 {@code 122004}）
     */
    void verify(String phone, String code);
}
