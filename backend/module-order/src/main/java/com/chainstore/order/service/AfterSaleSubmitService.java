package com.chainstore.order.service;

import com.chainstore.order.dto.AfterSaleCreateReqDTO;
import com.chainstore.order.dto.AfterSaleCreateRspDTO;

/**
 * 顾客提交售后申请的全链路编排服务：在独立 {@code READ_COMMITTED} 写事务中完成申请落库及零现金结算或退款单登记，
 * 事务提交后在无库锁状态下触发正现金渠道退款。
 */
public interface AfterSaleSubmitService {

    AfterSaleCreateRspDTO submit(String shopCode, long customerId, AfterSaleCreateReqDTO request);
}
