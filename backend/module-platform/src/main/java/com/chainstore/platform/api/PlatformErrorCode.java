package com.chainstore.platform.api;

import com.chainstore.common.error.ErrorCode;

/** 平台 / 商户模块错误码（模块号 11）。 */
public enum PlatformErrorCode implements ErrorCode {

    // 类别 1：鉴权 / 权限
    MERCHANT_SUSPENDED(111001, "店铺暂停营业"),
    LOGIN_FAILED(111002, "账号或密码错误"),
    LOGIN_LOCKED(111003, "登录失败次数过多，请 {0} 分钟后再试"),

    // 类别 2：业务规则
    APPLICATION_PENDING_EXISTS(112001, "该手机号已有待审核的入驻申请，请耐心等待"),
    PLAN_DISABLED(112002, "套餐已停用，不能分配给商户"),
    PLAN_EXPIRE_AT_INVALID(112003, "套餐有效期必须晚于当前时间"),
    INVENTORY_MODE_LOCKED(112004, "库存模式已设置，不能修改"),
    FULFILLMENT_REQUIRED(112005, "快递发货和到店自提至少开启一种"),
    PLAN_EXPIRED(112006, "套餐已到期，请先续期再恢复"),
    TOO_MANY_REQUESTS(112007, "操作过于频繁，请稍后再试"),
    LICENSE_FILE_INVALID(112008, "请上传营业执照"),
    LICENSE_FILE_TYPE_INVALID(112009, "营业执照只支持 JPG、PNG、PDF"),
    LOGO_FILE_TYPE_INVALID(112010, "店铺 Logo 只支持 JPG、PNG、WEBP"),

    // 类别 3：资源不存在 / 状态冲突
    SHOP_NOT_FOUND(113001, "店铺不存在"),
    APPLICATION_ALREADY_REVIEWED(113002, "该申请已审核，请刷新后查看"),
    MERCHANT_NOT_FOUND(113003, "商户不存在"),
    PLAN_NOT_FOUND(113004, "套餐不存在"),
    APPLICATION_NOT_FOUND(113005, "入驻申请不存在"),
    MERCHANT_STATUS_CONFLICT(113006, "商户当前状态不允许该操作，请刷新后查看"),

    // 类别 9：系统 / 第三方
    STORAGE_UNAVAILABLE(119001, "文件服务暂不可用");

    private final int code;
    private final String msg;

    PlatformErrorCode(int code, String msg) {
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
