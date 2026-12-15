package com.chainstore.fulfillment.api;

import java.util.Locale;

/** 物流服务对一个已订阅运单的监控状态（快递 100 推送里的 status）。 */
public enum TrackMonitorStatus {

    /** 监控中，之后还会推送 */
    POLLING,
    /** 结束：运单已签收，不再推送 */
    SHUTDOWN,
    /** 中止：长时间查不到轨迹或没有变化，不再推送；需要的话重新订阅 */
    ABORT,
    /** 物流服务重新推送了一次全量结果 */
    UPDATEALL,
    /** 不认识的取值 */
    UNKNOWN;

    public static TrackMonitorStatus of(String status) {
        if (status == null) {
            return UNKNOWN;
        }
        return switch (status.trim().toLowerCase(Locale.ROOT)) {
            case "polling" -> POLLING;
            case "shutdown" -> SHUTDOWN;
            case "abort" -> ABORT;
            case "updateall" -> UPDATEALL;
            default -> UNKNOWN;
        };
    }
}
