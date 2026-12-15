package com.chainstore.common.geo;

import com.chainstore.common.error.ErrorCode;

/** 地图服务的错误码（通用模块 10）。 */
public enum GeoErrorCode implements ErrorCode {

    GEO_REQUEST_INVALID(100101, "地址或位置信息无效"),
    GEO_DISABLED(109101, "地图服务未启用"),
    GEO_UNAVAILABLE(109102, "地图服务暂不可用，请稍后再试"),
    GEO_BUSY(109103, "地图服务繁忙，请稍后再试");

    private final int code;
    private final String msg;

    GeoErrorCode(int code, String msg) {
        this.code = code;
        this.msg = msg;
    }

    @Override
    public int code() {
        return code;
    }

    @Override
    public String msg() {
        return msg;
    }
}
