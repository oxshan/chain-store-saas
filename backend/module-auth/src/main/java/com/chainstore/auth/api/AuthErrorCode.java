package com.chainstore.auth.api;

import com.chainstore.common.error.ErrorCode;

/** 账号权限模块错误码（模块号 12）。 */
public enum AuthErrorCode implements ErrorCode {

    // 类别 0：参数 / 请求错误
    REGION_INVALID(120001, "所选省市区不正确"),

    // 类别 1：鉴权 / 权限
    CUSTOMER_DISABLED(121001, "账号已被停用"),
    /** 员工密码登录失败。不区分"账号不存在 / 未设置密码 / 密码错误"，避免探测手机号 */
    STAFF_LOGIN_FAILED(121002, "手机号或密码错误；首次登录请使用验证码登录"),
    STAFF_LOGIN_LOCKED(121003, "登录失败次数过多，请 {0} 分钟后再试"),
    STAFF_ACCOUNT_DISABLED(121004, "账号已被停用"),
    LOGIN_TICKET_INVALID(121005, "登录已过期，请重新登录"),
    MERCHANT_NOT_SELECTABLE(121006, "无法进入该商户：{0}"),
    OLD_PASSWORD_WRONG(121007, "原密码不正确"),

    // 类别 2：业务规则
    SMS_CODE_TOO_FREQUENT(122001, "发送过于频繁，请 {0} 秒后再试"),
    SMS_CODE_DAILY_LIMIT(122002, "该手机号今日获取验证码次数已达上限"),
    SMS_CODE_IP_LIMIT(122003, "当前网络获取验证码过于频繁，请稍后再试"),
    SMS_CODE_INVALID(122004, "验证码错误或已过期"),
    ADDRESS_LIMIT_EXCEEDED(122005, "收货地址最多保存 {0} 个"),
    STAFF_ALREADY_EXISTS(122006, "该手机号已经是本商户的员工"),
    ROLE_NOT_ASSIGNABLE(122007, "无权分配该角色"),
    STORES_REQUIRED(122008, "店长、店员至少分配一个门店"),
    STORE_INVALID(122009, "所选门店不存在"),
    STAFF_SELF_OPERATION(122010, "不能修改自己的角色、门店或状态"),
    STAFF_OWNER_IMMUTABLE(122011, "老板账号不能修改或停用"),
    OLD_PASSWORD_REQUIRED(122012, "请输入原密码"),
    STAFF_NAME_REQUIRED(122013, "新员工请填写姓名"),

    // 类别 3：资源不存在 / 状态冲突
    ADDRESS_NOT_FOUND(123001, "收货地址不存在"),
    STAFF_NOT_FOUND(123002, "员工不存在"),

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
