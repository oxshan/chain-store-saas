package com.chainstore.auth.dto;

/** 员工相关 DTO 共用的校验规则。 */
public final class StaffDtoPatterns {

    /** 中国大陆手机号 */
    public static final String PHONE = "^1[3-9]\\d{9}$";
    /** 8–32 位，至少包含字母和数字，只允许可见 ASCII 字符 */
    public static final String PASSWORD = "^(?=.*[A-Za-z])(?=.*\\d)[\\x21-\\x7E]{8,32}$";
    public static final String PASSWORD_MESSAGE = "密码为 8–32 位，需同时包含字母和数字";

    private StaffDtoPatterns() {
    }
}