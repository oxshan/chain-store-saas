package com.chainstore.order.service;

/** 跨商户订单定时兜底扫描服务（每次按批次只读扫描候选单后逐笔切入目标商户上下文处理）。 */
public interface OrderTimerScanService {

    /**
     * 扫描到期未支付 PAY 级订单并触发超时取消。
     *
     * @return 本批成功取消的订单数
     */
    int scanUnpaidTimeoutOrders();

    /**
     * 扫描到期已发货 SHOP 级订单并触发自动确认收货。
     *
     * @return 本批成功自动确认的订单数
     */
    int scanAutoConfirmOrders();

    /**
     * 扫描售后期到期的已收货 SHOP 级订单并触发自动完结。
     *
     * @return 本批成功自动完结的订单数
     */
    int scanAutoCompleteOrders();

    /**
     * 扫描存在超期未自提候选单的商户并逐商户标记超期状态。
     *
     * @return 本批实际标记为超期未自提的订单总数
     */
    int scanPickupOverdueOrders();

    /** 依次执行全部四类订单定时兜底扫描，单项扫描异常不阻断后续扫描。 */
    void runAllScans();
}
