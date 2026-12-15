package com.chainstore.store.api;

import com.chainstore.common.error.ErrorCode;

/** 门店与库存点模块错误码（模块号 13）。F3 实现时在各类别下按序号继续追加。 */
public enum StoreErrorCode implements ErrorCode {

    // 类别 2：业务规则
    PICKUP_NOT_ENABLED(132001, "该门店暂不支持到店自提"),
    PICKUP_SLOT_UNAVAILABLE(132002, "所选取货时间不可预约，请重新选择"),
    PICKUP_SLOT_FULL(132003, "所选取货时段已约满，请选择其他时段"),

    // 类别 3：资源不存在 / 状态冲突
    LOCATION_NOT_FOUND(133001, "门店不存在"),
    LOCATION_DISABLED(133002, "门店已停止营业"),

    // 类别 9：系统 / 配置
    HQ_WAREHOUSE_MISSING(139001, "店铺库存配置未完成，暂时无法下单");

    private final int code;
    private final String msg;

    StoreErrorCode(int code, String msg) {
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
