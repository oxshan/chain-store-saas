package com.chainstore.member.api;

import com.chainstore.common.error.ErrorCode;

/** 会员模块错误码（模块号 19）。 */
public enum MemberErrorCode implements ErrorCode {

    // 类别 0：参数 / 请求错误
    POINTS_MUST_BE_POSITIVE(190001, "积分数量必须大于 0"),
    AMOUNT_MUST_NOT_BE_NEGATIVE(190002, "金额不能为负数"),
    POINTS_ADJUST_ZERO(190003, "调整的积分不能为 0"),
    PHONE_FILTER_INVALID(190004, "请输入完整手机号或手机号后四位"),
    BIZ_NO_REQUIRED(190005, "业务单号不能为空，且不超过 64 个字符"),

    // 类别 2：业务规则
    POINTS_INSUFFICIENT(192001, "积分余额不足，当前可用 {0} 积分"),

    // 类别 3：资源不存在 / 状态冲突
    MEMBER_NOT_FOUND(193001, "会员不存在"),
    POINTS_BIZ_NO_CONFLICT(193002, "积分记账单号冲突");

    private final int code;
    private final String msg;

    MemberErrorCode(int code, String msg) {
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
