package com.chainstore.fulfillment.service;

/** 物流推送日志记录服务（独立事务，确保验签失败或业务异常也能落库留痕）。 */
public interface TrackNotifyLogService {

    void record(
            String provider,
            String companyCode,
            String waybillNo,
            String rawBody,
            boolean signatureValid,
            String processResult);
}
