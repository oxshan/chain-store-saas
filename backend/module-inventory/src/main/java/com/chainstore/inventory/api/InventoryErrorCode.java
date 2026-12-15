package com.chainstore.inventory.api;

import com.chainstore.common.error.ErrorCode;

/** 库存模块错误码（模块号 15）。这里先放跨模块会用到的；F6 实现时在各类别下按序号继续追加。 */
public enum InventoryErrorCode implements ErrorCode {

    // 类别 2：业务规则
    /** {@code data} 为 {@code List<}{@link com.chainstore.inventory.api.dto.StockShortage StockShortage}{@code >}，前端据此标出缺货的商品。 */
    STOCK_NOT_ENOUGH(152001, "部分商品库存不足，请修改数量后重试");

    private final int code;
    private final String msg;

    InventoryErrorCode(int code, String msg) {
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
