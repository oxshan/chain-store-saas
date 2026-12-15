package com.chainstore.fulfillment.api;

import java.util.List;

/**
 * 一个运单的全量轨迹（实时查询的结果，或推送里带的最新结果）。
 *
 * @param providerCompanyCode 物流服务方的公司编码
 * @param waybillNo           运单号
 * @param state               运单当前状态码：快递 100 的 state。本系统请求时开了高级状态，所以是高级物流状态值
 *                            （签收可能是 {@code 3}、{@code 301}–{@code 304}，拒签是 {@code 14}）；
 *                            按大类判断用 {@link #basicState()}
 * @param signed              是否已签收（快递 100 的 ischeck）
 * @param nodes               全量轨迹，最新的在最前；不会为 null
 */
public record TrackResult(String providerCompanyCode, String waybillNo, String state, boolean signed, List<TrackNode> nodes) {

    public TrackResult {
        nodes = nodes == null ? List.of() : List.copyOf(nodes);
    }

    /** 当前状态所属的物流状态值（大类）：{@code 0} 在途、{@code 1} 揽收、{@code 2} 疑难、{@code 3} 签收、{@code 4} 退签…… */
    public String basicState() {
        return TrackStates.basicOf(state);
    }
}
