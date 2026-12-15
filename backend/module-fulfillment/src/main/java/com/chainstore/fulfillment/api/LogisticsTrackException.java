package com.chainstore.fulfillment.api;

/**
 * 调用物流轨迹服务失败：请求发不出去、响应不合法，或物流服务返回了错误码。
 * 信息只进日志，不直接给用户看。
 */
public class LogisticsTrackException extends RuntimeException {

    private final String returnCode;

    public LogisticsTrackException(String message, Throwable cause) {
        super(message, cause);
        this.returnCode = null;
    }

    public LogisticsTrackException(String returnCode, String message) {
        super(message);
        this.returnCode = returnCode;
    }

    /** 物流服务返回的错误码（快递 100 的 returnCode，如 {@code 503} 验证签名失败）；请求本身失败时为 null。 */
    public String returnCode() {
        return returnCode;
    }
}
