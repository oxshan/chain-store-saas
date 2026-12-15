package com.chainstore.common.sms;

/** 短信通道发送失败。信息只进日志，不直接给用户看。 */
public class SmsSendException extends RuntimeException {

    public SmsSendException(String message) {
        super(message);
    }

    public SmsSendException(String message, Throwable cause) {
        super(message, cause);
    }
}
