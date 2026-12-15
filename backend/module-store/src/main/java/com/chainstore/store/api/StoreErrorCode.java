package com.chainstore.store.api;

import com.chainstore.common.error.ErrorCode;

/** 门店与库存点模块错误码（模块号 13）。F3 实现时在各类别下按序号继续追加。 */
public enum StoreErrorCode implements ErrorCode {

    // 类别 2：业务规则
    PICKUP_NOT_ENABLED(132001, "该门店暂不支持到店自提"),
    PICKUP_SLOT_UNAVAILABLE(132002, "所选取货时间不可预约，请重新选择"),
    PICKUP_SLOT_FULL(132003, "所选取货时段已约满，请选择其他时段"),
    SINGLE_MODE_STORE_LIMIT(132004, "单店模式仅支持一家门店，如需新增请先升级为连锁模式"),
    PLAN_STORE_LIMIT_REACHED(132005, "已达到当前套餐的门店与仓库数量上限，请升级套餐"),
    WAREHOUSE_NOT_ALLOWED_IN_SINGLE(132006, "单店模式不支持创建仓库"),
    HQ_WAREHOUSE_CANNOT_DISABLE(132007, "共享库存模式的总部仓不可停用"),
    REGION_INVALID(132008, "行政区划编码无效"),
    BUSINESS_HOURS_INVALID(132009, "营业时间格式无效，结束时间必须晚于开始时间"),
    PICKUP_RULE_INVALID(132010, "自提时段规则无效，请检查星期、时间段及是否重叠"),

    // 类别 3：资源不存在 / 状态冲突
    LOCATION_NOT_FOUND(133001, "门店不存在"),
    LOCATION_DISABLED(133002, "门店已停止营业"),
    LOCATION_CODE_EXISTS(133003, "门店编码已存在"),
    BLACKOUT_DATE_EXISTS(133004, "该不可预约日期已存在"),
    BLACKOUT_NOT_FOUND(133005, "不可预约日期不存在"),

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
