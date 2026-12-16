package com.chainstore.order.api;

import com.chainstore.common.error.ErrorCode;

/** 订单模块错误码（模块号 16）。 */
public enum OrderErrorCode implements ErrorCode {

    INVALID_QUANTITY(160001, "商品件数必须为正整数"),
    SHIPPING_ADDRESS_REQUIRED(160002, "请选择收货地址"),
    PICKUP_LOCATION_REQUIRED(160003, "请选择自提门店"),
    PICKUP_SLOT_REQUIRED(160004, "请选择自提日期和时段"),
    INVALID_CANCEL_REQUEST(160005, "取消订单的原因或操作人不正确"),

    PRODUCT_UNAVAILABLE(162001, "商品已下架或未在该门店销售"),
    STOCK_NOT_ENOUGH(162002, "商品库存不足，请修改数量后重试"),
    FULFILLMENT_CONFLICT(162003, "商品的配送方式不兼容，请分组结算"),
    PICKUP_NOT_SUPPORTED(162004, "所选门店不支持自提"),
    FULFILLMENT_NOT_ENABLED(162005, "商户未开通所选配送方式"),
    PICKUP_TOO_EARLY(162006, "所选时段早于最早可取时间"),
    COUPON_NOT_USABLE(162007, "所选优惠券不可用"),
    POINTS_NOT_ENOUGH(162008, "可用积分不足"),
    ORDER_CANCEL_NOT_ALLOWED(162009, "当前订单状态不允许取消"),
    ORDER_NOT_PAYABLE(162010, "订单已过期或无需支付"),
    ORDER_NOT_EXPIRED(162011, "订单尚未到达自动取消时间"),
    DELIVERY_UNAVAILABLE(162012, "部分商品无法配送到所选地区，请更换地址或商品"),
    QUOTE_INVALID(162013, "商品优惠信息已变更，请刷新后重试"),
    PICKUP_SLOT_UNAVAILABLE(162014, "所选取货时段不可预约，请重新选择"),
    ORDER_NOT_PICKUP(162015, "该订单不是门店自提订单"),
    ORDER_NOT_EXPRESS(162016, "该订单不是快递发货订单"),
    ORDER_NOT_SHIPPABLE(162017, "当前订单状态不允许发货"),
    SHIPMENT_ITEM_INVALID(162018, "发货商品明细不属于当前订单"),
    SHIPMENT_QUANTITY_EXCEEDED(162019, "商品发货数量超过剩余待发数量"),
    ORDER_NOT_VERIFIABLE(162020, "当前订单状态不允许核销"),
    ORDER_NOT_RECEIVABLE(162021, "当前订单状态不允许确认收货"),
    ORDER_NOT_DELETABLE(162022, "仅已完成、已取消或已关闭的订单支持删除"),

    ORDER_NOT_FOUND(163001, "订单不存在"),
    CART_ITEM_NOT_FOUND(163002, "购物车商品不存在"),
    ORDER_STATUS_CONFLICT(163003, "订单状态已变更，请刷新后重试"),
    ORDER_ALREADY_CANCELED(163004, "订单已取消，无法确认支付");

    private final int code;
    private final String msg;

    OrderErrorCode(int code, String msg) {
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
