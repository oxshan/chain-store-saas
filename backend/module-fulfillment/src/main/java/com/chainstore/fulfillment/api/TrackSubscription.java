package com.chainstore.fulfillment.api;

/**
 * 订阅请求。
 *
 * @param providerCompanyCode 物流服务方的公司编码（如 {@code shunfeng}）
 * @param waybillNo           运单号
 * @param phone               收件人或寄件人手机号（可只给后四位）；顺丰、中通要求提供，其他公司可为 null
 */
public record TrackSubscription(String providerCompanyCode, String waybillNo, String phone) {

    public TrackSubscription {
        if (providerCompanyCode == null || providerCompanyCode.isBlank()) {
            throw new IllegalArgumentException("providerCompanyCode 不能为空");
        }
        if (waybillNo == null || waybillNo.isBlank()) {
            throw new IllegalArgumentException("waybillNo 不能为空");
        }
        providerCompanyCode = providerCompanyCode.trim();
        waybillNo = waybillNo.trim();
        phone = phone == null || phone.isBlank() ? null : phone.trim();
    }
}
