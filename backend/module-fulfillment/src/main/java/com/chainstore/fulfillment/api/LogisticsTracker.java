package com.chainstore.fulfillment.api;

import java.util.Optional;

/**
 * 物流轨迹服务：订阅运单（之后轨迹变化由物流服务推送到回调地址）和实时查询。
 *
 * <p>第一期的实现对接快递 100 协议（物流模拟服务，或真实的快递 100）。
 * 公司编码一律是物流服务方的编码（{@code ful_logistics_company.provider_code}，如 {@code shunfeng}），不是本系统的编码。
 */
public interface LogisticsTracker {

    /**
     * 订阅一个运单。重复订阅同一个运单视为成功（发货后经本地消息表触发，可能重复调用）。
     *
     * @throws LogisticsTrackException 物流服务拒绝或请求失败；调用方按需重试
     */
    void subscribe(TrackSubscription subscription);

    /**
     * 实时查询全量轨迹。
     *
     * @param providerCompanyCode 物流服务方的公司编码
     * @param waybillNo           运单号
     * @param phone               收件人或寄件人手机号（可只给后四位）；顺丰、中通要求提供，其他公司可为 null
     * @return 物流服务还没有这个运单的轨迹时为空
     * @throws LogisticsTrackException 物流服务拒绝或请求失败
     */
    Optional<TrackResult> query(String providerCompanyCode, String waybillNo, String phone);
}
