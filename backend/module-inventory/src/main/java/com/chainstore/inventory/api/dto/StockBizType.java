package com.chainstore.inventory.api.dto;

/** 库存流水的业务类型（{@code inv_stock_ledger.biz_type}）。 */
public enum StockBizType {
    /** 下单扣减，bizNo = 店铺订单号 */
    ORDER_DEDUCT,
    /** 订单取消回补，bizNo = 店铺订单号 */
    ORDER_CANCEL_RETURN,
    /** 退款回补，bizNo = 售后单号 */
    REFUND_RETURN,
    /** 手工入库（库存模块后台），bizNo = 手工单号 */
    MANUAL_IN,
    /** 手工出库（库存模块后台），bizNo = 手工单号 */
    MANUAL_OUT
}
