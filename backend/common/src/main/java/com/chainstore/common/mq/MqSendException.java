package com.chainstore.common.mq;

/** 消息发送失败。 */
public class MqSendException extends RuntimeException {

    public MqSendException(String message, Throwable cause) {
        super(message, cause);
    }
}
