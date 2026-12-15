package com.chainstore.common.error;

/**
 * 错误码。每个模块在自己的 {@code api} 包里定义一个枚举实现本接口。
 *
 * <p>{@code code} 为 6 位整数：模块（2 位）+ 类别（1 位）+ 序号（3 位），见 api-conventions 第 4 节。
 * {@code msg} 可以带 {@link java.text.MessageFormat} 占位符（{@code {0}}、{@code {1}}…），
 * 由 {@link BizException} 的参数填充。
 */
public interface ErrorCode {

    int code();

    String msg();

    /**
     * 对应的 HTTP 状态码。业务错误一律 200，靠 {@code code} 区分；
     * 只有通用错误码里的 401 / 403 / 404 / 500 等协议级错误才覆盖这个方法，业务模块不要覆盖。
     */
    default int httpStatus() {
        return 200;
    }
}
