package com.chainstore.auth.internal.customer;

import com.chainstore.common.sms.SmsTemplate;

/** 验证码场景。与 {@code sys_sms_log.scene} 一致。 */
public enum SmsScene {

    /** 顾客手机号登录 */
    LOGIN(SmsTemplate.LOGIN_CODE),
    /** 商户入驻申请人查询审核进度（验证通过才返回申请资料） */
    MERCHANT_APPLICATION(SmsTemplate.VERIFY_CODE),
    /** 商户员工（老板、管理员、店长、店员）手机号登录；与顾客登录的验证码互不通用 */
    STAFF_LOGIN(SmsTemplate.LOGIN_CODE);

    private final SmsTemplate template;

    SmsScene(SmsTemplate template) {
        this.template = template;
    }

    public SmsTemplate template() {
        return template;
    }
}
