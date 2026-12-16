package com.chainstore.payment.service;

import com.chainstore.payment.api.NotificationRequest;
import com.chainstore.payment.bo.CallbackOutcomeBO;

/** 微信支付 / 退款异步回调处理服务。 */
public interface WechatCallbackService {

    CallbackOutcomeBO handleNotification(NotificationRequest request);
}
