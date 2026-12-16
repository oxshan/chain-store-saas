package com.chainstore.fulfillment.api;

import com.chainstore.common.error.ErrorCode;

/** 履约模块错误码（模块号 17）。 */
public enum FulfillmentErrorCode implements ErrorCode {

    // 类别 0：参数 / 请求错误
    FREIGHT_DEFAULT_RULE_REQUIRED(170001, "运费模板必须有且只有一条默认运费规则"),
    FREIGHT_REGION_INVALID(170002, "地区编码 {0} 不是有效的省份"),
    FREIGHT_REGION_DUPLICATED(170003, "{0} 在多条运费规则中重复设置"),
    FREIGHT_RULE_REGION_REQUIRED(170004, "指定地区的运费规则至少要选择一个省份"),
    FREIGHT_RULE_UNIT_INVALID(170005, "首件（首重）和续件（续重）必须大于 0"),
    DELIVERY_REGION_INVALID(170006, "收货地区不正确"),
    FREIGHT_PREVIEW_TEMPLATE_REQUIRED(170007, "请选择运费模板或填写模板内容"),
    SHIPMENT_ITEMS_EMPTY(170008, "发货商品明细不能为空"),
    SHIPMENT_QUANTITY_INVALID(170009, "发货数量必须大于 0"),
    RETURN_SHIPMENT_INVALID(170010, "寄回运单信息不正确"),

    // 类别 2：业务规则
    FREIGHT_TEMPLATE_IN_USE(172001, "该运费模板正在被 {0} 个商品使用，不能删除"),
    PICKUP_CODE_ALREADY_USED(172003, "核销码已使用"),
    PICKUP_CODE_VOID(172004, "核销码已作废"),
    PICKUP_LOCATION_MISMATCH(172005, "无权核销其他门店的订单"),
    LOGISTICS_COMPANY_INVALID(172006, "物流公司不存在或已停用"),

    // 类别 3：资源不存在 / 状态冲突
    FREIGHT_TEMPLATE_NOT_FOUND(173001, "运费模板不存在"),
    PICKUP_CODE_NOT_FOUND(173002, "核销码不存在"),
    SHIPMENT_NOT_FOUND(173003, "包裹不存在"),
    RETURN_SHIPMENT_CONFLICT(173004, "寄回运单已登记，请核对运单信息");

    private final int code;
    private final String msg;

    FulfillmentErrorCode(int code, String msg) {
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
