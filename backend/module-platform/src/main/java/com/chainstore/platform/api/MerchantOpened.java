package com.chainstore.platform.api;

/**
 * 商户开通事件：入驻申请审核通过、商户记录已创建。
 *
 * @param merchantId   新商户 ID
 * @param shopCode     店铺入口编码
 * @param shopName     店铺名称
 * @param businessMode 经营模式；单店商户需要一个默认门店
 * @param ownerPhone   老板手机号（入驻申请的联系人）
 * @param ownerName    老板姓名
 */
public record MerchantOpened(
        long merchantId, String shopCode, String shopName, BusinessMode businessMode, String ownerPhone, String ownerName) {
}
