package com.chainstore.common.error;

import java.text.MessageFormat;
import java.util.Objects;

/**
 * 业务异常。业务代码只抛这个异常，由全局异常处理器转换成统一响应体。
 *
 * <pre>{@code throw new BizException(InventoryErrorCode.STOCK_NOT_ENOUGH, skuName);}</pre>
 */
public class BizException extends RuntimeException {

    private final transient ErrorCode errorCode;
    private final transient Object data;

    public BizException(ErrorCode errorCode, Object... args) {
        this(errorCode, null, null, args);
    }

    private BizException(ErrorCode errorCode, Object data, Throwable cause, Object... args) {
        super(format(Objects.requireNonNull(errorCode, "errorCode"), args), cause);
        this.errorCode = errorCode;
        this.data = data;
    }

    /** 带上 {@code data}（例如参数校验的 errors）。 */
    public static BizException withData(ErrorCode errorCode, Object data, Object... args) {
        return new BizException(errorCode, data, null, args);
    }

    /** 保留原始异常，便于日志排查；原始异常不会出现在响应里。 */
    public static BizException withCause(ErrorCode errorCode, Throwable cause, Object... args) {
        return new BizException(errorCode, null, cause, args);
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public int code() {
        return errorCode.code();
    }

    public Object data() {
        return data;
    }

    private static String format(ErrorCode errorCode, Object[] args) {
        String pattern = errorCode.msg();
        if (args == null || args.length == 0) {
            return pattern;
        }
        return MessageFormat.format(pattern, args);
    }
}
