package com.chainstore.platform.api;

/**
 * 当前商户的基本信息。
 *
 * @param businessMode 经营模式：单店 / 连锁
 */
public record CurrentMerchant(long merchantId, String shopCode, String name, BusinessMode businessMode) {
}
