package com.chainstore.app.demo.enums;

import com.chainstore.common.error.ErrorCode;

/** 示例错误码。真实模块的错误码枚举放在各自的 {@code api} 包，用自己的模块号；这里借用通用模块号 10。 */
public enum DemoErrorCode implements ErrorCode {

    NOTE_TITLE_DUPLICATED(102901, "标题「{0}」已存在"),
    NOTE_NOT_FOUND(103901, "示例记录不存在");

    private final int code;
    private final String msg;

    DemoErrorCode(int code, String msg) {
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
