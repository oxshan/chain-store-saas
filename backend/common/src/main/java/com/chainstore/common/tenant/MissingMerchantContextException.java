package com.chainstore.common.tenant;

/**
 * 访问商户业务表时没有商户上下文。
 *
 * <p>这是代码缺陷（忘了设置上下文，或平台级表没有列入忽略清单），宁可报错也不能退化成不带商户条件的查询。
 */
public class MissingMerchantContextException extends IllegalStateException {

    public MissingMerchantContextException() {
        super("当前没有商户上下文，拒绝访问商户业务表");
    }
}
