package com.chainstore.mock.logistics;

import com.chainstore.mock.logistics.WaybillService.Advanced;
import com.chainstore.mock.logistics.WaybillStore.PushLog;
import com.chainstore.mock.logistics.WaybillStore.PushTask;
import com.chainstore.mock.logistics.WaybillStore.Trace;
import com.chainstore.mock.logistics.WaybillStore.Waybill;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 给自动化测试用的 JSON 接口（不需要签名，模拟服务不对外网开放）：查运单、轨迹、推送记录，手动推进，重发推送。
 * 这些不是快递 100 的接口。
 */
@RestController
public class WaybillApiController {

    private final WaybillStore store;
    private final WaybillService waybills;
    private final PushService pushes;

    public WaybillApiController(WaybillStore store, WaybillService waybills, PushService pushes) {
        this.store = store;
        this.waybills = waybills;
        this.pushes = pushes;
    }

    public record WaybillView(String com, String num, String state, String stateName, String monitorStatus,
            boolean autoAdvance, LocalDateTime nextAdvanceAt, boolean subscribed, String callbackUrl, String resultv2,
            LocalDateTime createdAt, LocalDateTime updatedAt) {

        static WaybillView of(Waybill w) {
            return new WaybillView(w.com(), w.num(), w.stateCode(), w.state().displayName(), w.monitorStatus(),
                    w.autoAdvance(), w.nextAdvanceAt(), w.subscribed(), w.callbackUrl(), w.resultv2(), w.createdAt(),
                    w.updatedAt());
        }
    }

    public record TraceView(LocalDateTime time, String state, String stateName, String context) {
    }

    public record PushView(long taskId, String trigger, String status, int attempts, String param, String sign,
            LocalDateTime nextAttemptAt, LocalDateTime createdAt) {
    }

    public record PushLogView(long taskId, int attempt, boolean success, Integer httpStatus, String responseBody,
            String error, LocalDateTime createdAt) {
    }

    /** 轨迹、推送任务、推送记录都是最新的在最前。 */
    public record WaybillDetail(WaybillView waybill, List<TraceView> traces, List<PushView> pushes, List<PushLogView> pushLogs) {
    }

    public record ErrorResponse(String code, String message) {
    }

    @GetMapping("/api/waybills")
    public List<WaybillView> list(@RequestParam(required = false) String num, @RequestParam(defaultValue = "200") int limit) {
        return store.recent(num, limit).stream().map(WaybillView::of).toList();
    }

    @GetMapping("/api/waybills/{com}/{num}")
    public ResponseEntity<Object> detail(@PathVariable String com, @PathVariable String num) {
        return store.find(com, num).<ResponseEntity<Object>>map(w -> ResponseEntity.ok(detailOf(w))).orElseGet(this::notFound);
    }

    /** 手动推进并马上推送。{@code state} 是高级物流状态值（如 301、6、14）或状态名（如 SIGNED）。 */
    @PostMapping("/api/waybills/{com}/{num}/advance")
    public ResponseEntity<Object> advance(@PathVariable String com, @PathVariable String num, @RequestParam String state,
            @RequestParam(required = false) String context) {
        Optional<Waybill> waybill = store.find(com, num);
        if (waybill.isEmpty()) {
            return notFound();
        }
        Optional<TrackState> target = parseState(state);
        if (target.isEmpty()) {
            return ResponseEntity.badRequest().body(new ErrorResponse("BAD_REQUEST", "state 不正确"));
        }
        Optional<Advanced> advanced = waybills.advance(waybill.get().id(), target.get(), context);
        if (advanced.isEmpty()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorResponse("FINISHED", "运单已结束，不能再推进"));
        }
        if (advanced.get().pushTaskId() != null) {
            pushes.dispatch(advanced.get().pushTaskId());
        }
        return ResponseEntity.ok(detailOf(store.find(waybill.get().id()).orElseThrow()));
    }

    /** 把当前的全量轨迹再推送一次（监控状态 updateall）。 */
    @PostMapping("/api/waybills/{com}/{num}/resend")
    public ResponseEntity<Object> resend(@PathVariable String com, @PathVariable String num) {
        Optional<Waybill> waybill = store.find(com, num);
        if (waybill.isEmpty()) {
            return notFound();
        }
        Optional<Long> taskId = waybills.resend(waybill.get().id());
        if (taskId.isEmpty()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorResponse("NOT_SUBSCRIBED", "运单还没有被订阅"));
        }
        pushes.dispatch(taskId.get());
        return ResponseEntity.ok(detailOf(store.find(waybill.get().id()).orElseThrow()));
    }

    static Optional<TrackState> parseState(String state) {
        if (state == null || state.isBlank()) {
            return Optional.empty();
        }
        String text = state.trim();
        Optional<TrackState> byCode = TrackState.ofCode(text);
        if (byCode.isPresent()) {
            return byCode;
        }
        try {
            return Optional.of(TrackState.valueOf(text.toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private WaybillDetail detailOf(Waybill waybill) {
        List<TraceView> traces = store.traces(waybill.id()).stream()
                .map((Trace t) -> new TraceView(t.traceTime(), t.stateCode(), t.state().displayName(), t.context())).toList();
        List<PushView> tasks = store.tasks(waybill.id()).stream()
                .map((PushTask t) -> new PushView(t.id(), t.triggerType(), t.status(), t.attempts(), t.param(), t.sign(),
                        t.nextAttemptAt(), t.createdAt())).toList();
        List<PushLogView> logs = store.logs(waybill.id()).stream()
                .map((PushLog l) -> new PushLogView(l.taskId(), l.attempt(), l.success(), l.httpStatus(), l.responseBody(),
                        l.error(), l.createdAt())).toList();
        return new WaybillDetail(WaybillView.of(waybill), traces, tasks, logs);
    }

    private ResponseEntity<Object> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse("NOT_FOUND", "运单不存在"));
    }
}
