package com.chainstore.auth.api;

import com.chainstore.common.error.ErrorCode;

/** 账号权限模块错误码（模块号 12）。 */
public enum AuthErrorCode implements ErrorCode {

    // 类别 0：参数 / 请求错误
    REGION_INVALID(120001, "所选省市区不正确"),

    // 类别 1：鉴权 / 权限
    CUSTOMER_DISABLED(121001, "账号已被停用"),

    // 类别 2：业务规则
    SMS_CODE_TOO_FREQUENT(122001, "发送过于频繁，请 {0} 秒后再试"),
    SMS_CODE_DAILY_LIMIT(122002, "该手机号今日获取验证码次数已达上限"),
    SMS_CODE_IP_LIMIT(122003, "当前网络获取验证码过于频繁，请稍后再试"),
    SMS_CODE_INVALID(122004, "验证码错误或已过期"),
    ADDRESS_LIMIT_EXCEEDED(122005, "收货地址最多保存 {0} 个"),

    // 类别 3：资源不存在 / 状态冲突
    SHOP_NOT_FOUND(123001, "店铺不存在或已停业"),
    ADDRESS_NOT_FOUND(123002, "收货地址不存在"),

    // 类别 9：系统 / 第三方
    SMS_SEND_FAILED(129001, "短信发送失败，请稍后再试");

    private final int code;
    private final String msg;

    AuthErrorCode(int code, String msg) {
        this.code = code;
        this.msg = msg;
    }

    @Override
    public int code() {
        return code;
    }

    @Override
    public String msg() {
        return msg;
    }
}
