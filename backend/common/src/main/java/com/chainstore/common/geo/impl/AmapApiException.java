package com.chainstore.common.geo.impl;

/** 高德返回 {@code status=0} 时的原始错误，作为 {@link com.chainstore.common.error.BizException} 的 cause 保留，便于排查。 */
public class AmapApiException extends RuntimeException {

    private final String infocode;
    private final String info;

    public AmapApiException(String infocode, String info) {
        super("高德接口返回错误 " + infocode + " " + info);
        this.infocode = infocode;
        this.info = info;
    }

    public String infocode() {
        return infocode;
    }

    public String info() {
        return info;
    }
}
