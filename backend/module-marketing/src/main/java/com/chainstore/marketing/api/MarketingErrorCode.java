package com.chainstore.marketing.api;

import com.chainstore.common.error.ErrorCode;

/** 营销模块错误码（模块号 20）。 */
public enum MarketingErrorCode implements ErrorCode {

    // 类别 0：参数 / 校验
    COUPON_PARAM_INVALID(200001, "优惠券参数非法：{0}"),
    FULL_REDUCTION_TIER_INVALID(200002, "满减阶梯非法：{0}"),
    FULL_REDUCTION_TIME_INVALID(200003, "活动结束时间必须晚于开始时间"),
    SCOPE_TARGET_REQUIRED(200004, "指定范围时目标列表不能为空"),
    SCOPE_TARGET_NOT_FOUND(200005, "适用门店或商品不存在"),
    PRICING_PARAM_INVALID(200006, "计价参数非法：{0}"),

    // 类别 2：业务规则
    COUPON_OUT_OF_STOCK(202001, "优惠券已领完"),
    COUPON_LIMIT_EXCEEDED(202002, "已超出每人限领张数"),
    COUPON_TEMPLATE_STOPPED(202003, "优惠券已停用"),
    COUPON_TEMPLATE_EXPIRED(202004, "优惠券已过期，无法领取"),
    COUPON_NOT_USABLE(202005, "优惠券不可用：{0}"),
    FULL_REDUCTION_CONFLICT(202006, "同一商品在重叠时间与门店下已参与满减活动：{0}"),
    COUPON_RULE_LOCKED(202007, "已发放的优惠券不可修改面额、门槛或类型"),
    COUPON_TOTAL_QTY_TOO_SMALL(202008, "发放总量不能小于已发放数量"),

    // 类别 3：资源不存在 / 状态冲突
    COUPON_TEMPLATE_NOT_FOUND(203001, "优惠券模板不存在"),
    MEMBER_COUPON_NOT_FOUND(203002, "用户优惠券不存在"),
    FULL_REDUCTION_NOT_FOUND(203003, "满减活动不存在"),
    COUPON_STATUS_CONFLICT(203004, "用户优惠券状态冲突");

    private final int code;
    private final String msg;

    MarketingErrorCode(int code, String msg) {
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
