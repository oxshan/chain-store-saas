package com.chainstore.mock.map.service;

import com.chainstore.mock.map.enums.AmapInfo;

/** 按高德协议返回 {@code status=0} 的错误（HTTP 仍是 200）。 */
public class AmapException extends RuntimeException {

    private final transient AmapInfo info;

    public AmapException(AmapInfo info) {
        super(info.name());
        this.info = info;
    }

    public AmapInfo info() {
        return info;
    }
}
