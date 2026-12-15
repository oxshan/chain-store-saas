package com.chainstore.common.web;

import java.util.UUID;
import org.slf4j.MDC;

/** 当前请求的链路追踪 ID，存放在日志 MDC 的 {@code traceId} 里。 */
public final class TraceContext {

    public static final String MDC_KEY = "traceId";
    public static final String HEADER = "X-Trace-Id";

    private TraceContext() {
    }

    /** 当前 traceId；不在请求线程里（例如定时任务、消息消费）时返回 {@code null}。 */
    public static String current() {
        return MDC.get(MDC_KEY);
    }

    public static String newTraceId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    static void bind(String traceId) {
        MDC.put(MDC_KEY, traceId);
    }

    static void clear() {
        MDC.remove(MDC_KEY);
    }
}
