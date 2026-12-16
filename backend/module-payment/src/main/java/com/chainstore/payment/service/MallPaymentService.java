package com.chainstore.payment.service;

import com.chainstore.payment.dto.CreatePaymentReqDTO;
import com.chainstore.payment.dto.CreatePaymentRspDTO;
import com.chainstore.payment.dto.PaymentStatusRspDTO;

/** C 端发起支付与查询支付结果服务。 */
public interface MallPaymentService {

    CreatePaymentRspDTO createPayment(String shopCode, long customerId, CreatePaymentReqDTO request, String clientIp);

    PaymentStatusRspDTO getPaymentStatus(String shopCode, long customerId, long payOrderId, boolean sync);
}
