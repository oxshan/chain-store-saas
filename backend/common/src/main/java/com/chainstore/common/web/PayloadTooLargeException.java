package com.chainstore.common.web;

import java.io.IOException;

/** 请求体超过大小限制。 */
public class PayloadTooLargeException extends IOException {

    public PayloadTooLargeException(long limitBytes) {
        super("请求体超过 " + limitBytes + " 字节");
    }
}
