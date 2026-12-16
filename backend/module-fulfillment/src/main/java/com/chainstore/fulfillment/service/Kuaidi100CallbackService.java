package com.chainstore.fulfillment.service;

import com.chainstore.fulfillment.dto.Kuaidi100CallbackRspDTO;

/** 快递 100 异步推送回调处理服务。 */
public interface Kuaidi100CallbackService {

    Kuaidi100CallbackRspDTO handlePush(String param, String sign);
}
