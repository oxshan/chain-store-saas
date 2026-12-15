package com.chainstore.fulfillment.api;

/**
 * 物流服务推送到回调地址的内容，验签并解析之后的结果。
 *
 * @param signatureValid 签名是否正确。为 false 时这条推送无效：其余字段只是尽力解析出来给日志用的，不能用来更新业务数据
 * @param monitorStatus  监控状态；解析不出来时是 {@link TrackMonitorStatus#UNKNOWN}
 * @param message        监控状态相关的消息（如「3天查询无记录」）；可能为 null
 * @param result         最新的全量轨迹；推送内容不是合法的结构时为 null
 */
public record TrackPush(boolean signatureValid, TrackMonitorStatus monitorStatus, String message, TrackResult result) {

    /** 签名正确且带有轨迹结果，可以用来更新业务数据。 */
    public boolean usable() {
        return signatureValid && result != null;
    }
}
