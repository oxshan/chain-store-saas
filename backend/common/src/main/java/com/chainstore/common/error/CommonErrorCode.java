package com.chainstore.common.error;

/** 通用错误码（模块号 10）。 */
public enum CommonErrorCode implements ErrorCode {

    // 类别 0：参数 / 请求错误
    PARAM_INVALID(100001, "参数校验失败"),
    REQUEST_MALFORMED(100002, "请求格式错误"),
    IDEMPOTENCY_KEY_REQUIRED(100003, "缺少请求头 Idempotency-Key"),
    IDEMPOTENCY_KEY_INVALID(100004, "请求头 Idempotency-Key 格式不正确"),
    SORT_NOT_ALLOWED(100005, "不支持的排序方式：{0}"),
    CURSOR_INVALID(100006, "分页游标无效"),
    METHOD_NOT_ALLOWED(100007, "请求方法不支持", 405),
    MEDIA_TYPE_NOT_SUPPORTED(100008, "请求内容类型不支持", 415),
    PAYLOAD_TOO_LARGE(100009, "请求体过大", 413),

    // 类别 1：鉴权 / 权限
    UNAUTHORIZED(101001, "未登录或登录已失效", 401),
    FORBIDDEN(101002, "无权限访问", 403),

    // 类别 3：资源不存在 / 状态冲突
    NOT_FOUND(103001, "请求的地址不存在", 404),
    REQUEST_IN_PROGRESS(103002, "请求正在处理中，请勿重复提交"),

    // 类别 9：系统 / 第三方
    INTERNAL_ERROR(109001, "系统繁忙，请稍后再试", 500);

    private final int code;
    private final String msg;
    private final int httpStatus;

    CommonErrorCode(int code, String msg) {
        this(code, msg, 200);
    }

    CommonErrorCode(int code, String msg, int httpStatus) {
        this.code = code;
        this.msg = msg;
        this.httpStatus = httpStatus;
    }

    @Override
    public int code() {
        return code;
    }

    @Override
    public String msg() {
        return msg;
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }
}
