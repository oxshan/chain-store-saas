package com.chainstore.payment.internal.wechat;

/**
 * 模拟子商户号登记契约（服务商模式，PRD M7）。
 *
 * <p>在发起支付前，对存量占位子商户号（如 {@code MOCK-<shopCode>}）做幂等补登记，避免模拟服务报 {@code MCH_NOT_EXISTS}。
 * 未启用模拟子商户分配时由 no-op 实现兜底。
 */
public interface SubMerchantRegistrar {

    /**
     * 确保指定子商户号已在微信支付模拟服务中登记；已登记时幂等返回。
     *
     * @param subMchid 子商户号（最长 32 位）
     * @param name     商户名称（用于模拟服务控制台展示，可为空）
     */
    void ensureRegistered(String subMchid, String name);
}
