package com.chainstore.mock.logistics.service.impl;

import com.chainstore.mock.logistics.enums.TrackState;
import com.chainstore.mock.logistics.model.Waybill;
import com.chainstore.mock.logistics.model.WaybillTrace;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 按快递 100 的结构拼查询结果：实时查询的返回体和推送里的 {@code lastResult} 是同一个结构。
 *
 * <p>{@code resultv2}：空 = 只有 time / ftime / context；1 = 加物流状态名称和行政区域；
 * 4、8 = 再加高级物流状态值（statusCode）、位置、路由信息，此时顶层 state 也是高级物流状态值。
 * 预计到达时间、预估路线（resultv2=8）没有模拟。
 */
final class ResultBuilder {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private ResultBuilder() {
    }

    /** @param tracesNewestFirst 全量轨迹，最新的在最前（快递 100 的默认顺序） */
    static Map<String, Object> lastResult(Waybill waybill, List<WaybillTrace> tracesNewestFirst, String resultv2, boolean ascending) {
        boolean withArea = "1".equals(resultv2) || advanced(resultv2);
        boolean advanced = advanced(resultv2);
        TrackState state = waybill.resolveState();

        List<Map<String, Object>> data = new ArrayList<>();
        for (WaybillTrace trace : tracesNewestFirst) {
            TrackState traceState = trace.resolveState();
            Map<String, Object> item = new LinkedHashMap<>();
            String time = trace.getTraceTime().format(TIME);
            item.put("time", time);
            item.put("context", trace.getContext());
            item.put("ftime", time);
            if (withArea) {
                item.put("areaCode", traceState.area().areaCode());
                item.put("areaName", traceState.area().areaName());
                item.put("status", advanced ? traceState.displayName() : traceState.basicName());
            }
            if (advanced) {
                item.put("location", traceState.area().location());
                item.put("areaCenter", traceState.area().center());
                item.put("areaPinYin", traceState.area().pinyin());
                item.put("statusCode", traceState.code());
            }
            data.add(item);
        }
        if (ascending) {
            data = data.reversed();
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("message", "ok");
        result.put("nu", waybill.getNum());
        result.put("ischeck", state.signed() ? "1" : "0");
        result.put("com", waybill.getCom());
        result.put("status", "200");
        result.put("data", data);
        result.put("state", advanced ? state.code() : state.basicCode());
        result.put("condition", state.signed() ? "F00" : "00");
        if (advanced && !tracesNewestFirst.isEmpty()) {
            Map<String, Object> route = new LinkedHashMap<>();
            route.put("from", place(TrackState.COLLECTED.area()));
            route.put("cur", place(tracesNewestFirst.getFirst().resolveState().area()));
            route.put("to", place(TrackState.SIGNED.area()));
            result.put("routeInfo", route);
            result.put("isLoop", false);
        }
        return result;
    }

    /** 推送的 param：监控状态 + 全量查询结果。 */
    static Map<String, Object> pushParam(Waybill waybill, List<WaybillTrace> tracesNewestFirst, String monitorStatus) {
        TrackState state = waybill.resolveState();
        Map<String, Object> param = new LinkedHashMap<>();
        param.put("status", monitorStatus);
        param.put("billstatus", state.signed() ? "check" : "got");
        param.put("message", state.basicName());
        param.put("autoCheck", "0");
        param.put("comOld", "");
        param.put("comNew", "");
        param.put("lastResult", lastResult(waybill, tracesNewestFirst, waybill.getResultv2(), false));
        return param;
    }

    private static boolean advanced(String resultv2) {
        return "4".equals(resultv2) || "8".equals(resultv2);
    }

    private static Map<String, Object> place(TrackState.Area area) {
        Map<String, Object> place = new LinkedHashMap<>();
        place.put("number", area.areaCode());
        place.put("name", area.areaName());
        return place;
    }
}
