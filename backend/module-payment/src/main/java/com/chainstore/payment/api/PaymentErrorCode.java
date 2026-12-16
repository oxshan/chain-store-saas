package com.chainstore.payment.api;

import com.chainstore.common.error.ErrorCode;

/** 支付模块错误码（模块号 18）。 */
public enum PaymentErrorCode implements ErrorCode {

    // 类别 0：参数 / 请求错误
    NOTIFICATION_INVALID(180001, "支付通知验签失败"),
    CHANNEL_REQUEST_REJECTED(180002, "支付渠道未受理该请求"),
    INVALID_RETURN_URL(180003, "支付回跳地址不合法"),
    INVALID_REFUND_REQUEST(180004, "售后退款参数不正确"),

    // 类别 2：业务规则
    SUB_MERCHANT_NOT_CONFIGURED(182001, "商户尚未配置收款账号"),
    PAYMENT_AMOUNT_MISMATCH(182002, "支付金额与订单不一致"),
    REFUND_QUOTA_EXCEEDED(182003, "退款金额超过可退额度"),

    // 类别 3：资源不存在 / 状态冲突
    CHANNEL_ORDER_NOT_FOUND(183001, "支付单不存在"),
    CHANNEL_REFUND_NOT_FOUND(183002, "退款单不存在"),
    CHANNEL_ORDER_PAID(183003, "订单已支付"),
    CHANNEL_ORDER_CLOSED(183004, "订单已关闭，请重新下单"),
    PAYMENT_NOT_FOUND(183005, "支付记录不存在"),
    REFUND_CONFLICT(183006, "退款登记冲突，请核对售后申请"),

    // 类别 9：系统 / 第三方
    CHANNEL_UNAVAILABLE(189001, "支付服务暂时不可用，请稍后再试");

    private final int code;
    private final String msg;

    PaymentErrorCode(int code, String msg) {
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
