package com.chainstore.common.security;

/** 三端各自一套 token：签名密钥不同，互不通用。 */
public enum Realm {

    /** 平台后台，对应 {@code /api/platform/**} */
    PLATFORM,
    /** 商户后台，对应 {@code /api/merchant/**}；token 里带 merchantId */
    MERCHANT,
    /** C 端顾客，对应 {@code /api/mall/**} */
    CUSTOMER;

    /** Spring Security 里的权限名，例如 {@code REALM_MERCHANT}。 */
    public String authority() {
        return "REALM_" + name();
    }
}
