package com.chainstore.mock.map.enums;

/** 高德 Web 服务 API 的 info / infocode（取自官方 "info 状态表"，只列模拟服务会返回的）。 */
public enum AmapInfo {

    OK("10000"),
    INVALID_USER_KEY("10001"),
    SERVICE_NOT_AVAILABLE("10002"),
    INVALID_USER_SIGNATURE("10007"),
    INVALID_PARAMS("20000"),
    MISSING_REQUIRED_PARAMS("20001"),
    UNKNOWN_ERROR("20003"),
    INSUFFICIENT_ABROAD_PRIVILEGES("20011");

    private final String infocode;

    AmapInfo(String infocode) {
        this.infocode = infocode;
    }

    public String infocode() {
        return infocode;
    }
}
