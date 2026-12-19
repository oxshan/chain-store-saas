package com.chainstore.auth.dto;

/** 顾客相关 DTO 共用的校验规则。 */
public final class CustomerDtoPatterns {

    /** 中国大陆手机号 */
    public static final String PHONE = "^1[3-9]\\d{9}$";

    private CustomerDtoPatterns() {
    }
}
