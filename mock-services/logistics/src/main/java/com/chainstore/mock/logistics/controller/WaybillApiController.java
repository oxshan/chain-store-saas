package com.chainstore.mock.logistics.controller;

import com.chainstore.mock.logistics.bo.AdvanceResultBO;
import com.chainstore.mock.logistics.dto.LogisticsErrorRspDTO;
import com.chainstore.mock.logistics.dto.WaybillRspDTO;
import com.chainstore.mock.logistics.enums.TrackState;
import com.chainstore.mock.logistics.service.PushService;
import com.chainstore.mock.logistics.service.WaybillService;
import java.util.List;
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

    private final WaybillService waybills;
    private final PushService pushes;

    public WaybillApiController(WaybillService waybills, PushService pushes) {
        this.waybills = waybills;
        this.pushes = pushes;
    }

    @GetMapping("/api/waybills")
    public List<WaybillRspDTO> list(@RequestParam(required = false) String num, @RequestParam(defaultValue = "200") int limit) {
        return waybills.recent(num, limit);
    }

    @GetMapping("/api/waybills/{com}/{num}")
    public ResponseEntity<Object> detail(@PathVariable String com, @PathVariable String num) {
        return waybills.findDetail(com, num).<ResponseEntity<Object>>map(ResponseEntity::ok).orElseGet(this::notFound);
    }

    /** 手动推进并马上推送。{@code state} 是高级物流状态值（如 301、6、14）或状态名（如 SIGNED）。 */
    @PostMapping("/api/waybills/{com}/{num}/advance")
    public ResponseEntity<Object> advance(@PathVariable String com, @PathVariable String num, @RequestParam String state,
            @RequestParam(required = false) String context) {
        Optional<Long> waybillId = waybills.findId(com, num);
        if (waybillId.isEmpty()) {
            return notFound();
        }
        Optional<TrackState> target = TrackState.parse(state);
        if (target.isEmpty()) {
            return ResponseEntity.badRequest().body(new LogisticsErrorRspDTO("BAD_REQUEST", "state 不正确"));
        }
        Optional<AdvanceResultBO> advanced = waybills.advance(waybillId.get(), target.get(), context);
        if (advanced.isEmpty()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new LogisticsErrorRspDTO("FINISHED", "运单已结束，不能再推进"));
        }
        if (advanced.get().getPushTaskId() != null) {
            pushes.dispatch(advanced.get().getPushTaskId());
        }
        return ResponseEntity.ok(waybills.findDetail(waybillId.get()).orElseThrow());
    }

    /** 把当前的全量轨迹再推送一次（监控状态 updateall）。 */
    @PostMapping("/api/waybills/{com}/{num}/resend")
    public ResponseEntity<Object> resend(@PathVariable String com, @PathVariable String num) {
        Optional<Long> waybillId = waybills.findId(com, num);
        if (waybillId.isEmpty()) {
            return notFound();
        }
        Optional<Long> taskId = waybills.resend(waybillId.get());
        if (taskId.isEmpty()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new LogisticsErrorRspDTO("NOT_SUBSCRIBED", "运单还没有被订阅"));
        }
        pushes.dispatch(taskId.get());
        return ResponseEntity.ok(waybills.findDetail(waybillId.get()).orElseThrow());
    }

    private ResponseEntity<Object> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new LogisticsErrorRspDTO("NOT_FOUND", "运单不存在"));
    }
}
