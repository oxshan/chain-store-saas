package com.chainstore.product.api;

import com.chainstore.common.error.ErrorCode;

/** 商品模块错误码（模块号 14）。这里先放跨模块会用到的；F5 实现时在各类别下按序号继续追加。 */
public enum ProductErrorCode implements ErrorCode {

    // 类别 2：业务规则
    PRODUCT_OFF_SHELF(142001, "商品「{0}」已下架"),
    PRODUCT_UNAVAILABLE(142002, "部分商品已失效，请返回购物车重新选择"),

    // 类别 3：资源不存在 / 状态冲突
    PRODUCT_NOT_FOUND(143001, "商品不存在");

    private final int code;
    private final String msg;

    ProductErrorCode(int code, String msg) {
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
