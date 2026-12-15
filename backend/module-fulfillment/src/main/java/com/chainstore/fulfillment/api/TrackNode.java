package com.chainstore.fulfillment.api;

import java.time.LocalDateTime;

/**
 * 一条物流轨迹。
 *
 * @param time      轨迹时间（Asia/Shanghai）
 * @param context   轨迹内容
 * @param stateCode 这条轨迹的状态码：快递 100 的高级物流状态值（如 {@code 1001}、{@code 301}、{@code 14}）；物流服务没给时为 null。
 *                  要按大类判断（签收、退签……）时用 {@link TrackStates#basicOf(String)}
 * @param stateName 状态名称（如「到达派件城市」）；没给时为 null
 * @param areaName  所在地区（如「上海,上海市,浦东新区」）；没给时为 null
 */
public record TrackNode(LocalDateTime time, String context, String stateCode, String stateName, String areaName) {
}
