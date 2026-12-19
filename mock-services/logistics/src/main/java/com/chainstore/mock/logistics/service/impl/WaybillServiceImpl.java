package com.chainstore.mock.logistics.service.impl;

import com.chainstore.mock.logistics.bo.AdvanceResultBO;
import com.chainstore.mock.logistics.bo.PushLogDetailBO;
import com.chainstore.mock.logistics.bo.WaybillPageBO;
import com.chainstore.mock.logistics.bo.WaybillPageDetailBO;
import com.chainstore.mock.logistics.bo.WaybillTracePageBO;
import com.chainstore.mock.logistics.config.LogisticsProperties;
import com.chainstore.mock.logistics.convert.WaybillConvert;
import com.chainstore.mock.logistics.dto.PushLogRspDTO;
import com.chainstore.mock.logistics.dto.PushTaskRspDTO;
import com.chainstore.mock.logistics.dto.WaybillDetailRspDTO;
import com.chainstore.mock.logistics.dto.WaybillRspDTO;
import com.chainstore.mock.logistics.dto.WaybillTraceRspDTO;
import com.chainstore.mock.logistics.enums.SubscribeOutcome;
import com.chainstore.mock.logistics.enums.TrackState;
import com.chainstore.mock.logistics.mapper.PushLogMapper;
import com.chainstore.mock.logistics.mapper.PushTaskMapper;
import com.chainstore.mock.logistics.mapper.WaybillMapper;
import com.chainstore.mock.logistics.mapper.WaybillTraceMapper;
import com.chainstore.mock.logistics.model.Waybill;
import com.chainstore.mock.logistics.model.WaybillTrace;
import com.chainstore.mock.logistics.service.PushService;
import com.chainstore.mock.logistics.service.WaybillService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** {@link WaybillService} 实现。 */
@Service
public class WaybillServiceImpl implements WaybillService {

    private static final int MAX_CONTEXT_LENGTH = 500;
    private static final int ADVANCE_BATCH = 200;

    private final WaybillMapper waybillMapper;
    private final WaybillTraceMapper traceMapper;
    private final PushTaskMapper pushTaskMapper;
    private final PushLogMapper pushLogMapper;
    private final PushService pushService;
    private final LogisticsProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;

    public WaybillServiceImpl(WaybillMapper waybillMapper, WaybillTraceMapper traceMapper, PushTaskMapper pushTaskMapper,
            PushLogMapper pushLogMapper, PushService pushService, LogisticsProperties properties, TransactionTemplate tx,
            Clock clock) {
        this.waybillMapper = waybillMapper;
        this.traceMapper = traceMapper;
        this.pushTaskMapper = pushTaskMapper;
        this.pushLogMapper = pushLogMapper;
        this.pushService = pushService;
        this.properties = properties;
        this.tx = tx;
        this.clock = clock;
    }

    @Override
    public Waybill findOrCreate(String com, String num) {
        Waybill existing = waybillMapper.selectByComAndNum(com, num);
        if (existing != null) {
            return existing;
        }
        try {
            return tx.execute(status -> {
                LocalDateTime now = LocalDateTime.now(clock);
                boolean auto = properties.autoAdvance();
                Waybill waybill = new Waybill();
                waybill.setCom(com);
                waybill.setNum(num);
                waybill.setStateCode(TrackState.COLLECTED.code());
                waybill.setMonitorStatus(Waybill.MONITOR_POLLING);
                waybill.setAutoAdvance(auto);
                waybill.setNextAdvanceAt(auto ? now.plus(properties.advanceInterval()) : null);
                waybill.setSubscribed(false);
                waybill.setCreatedAt(now);
                waybill.setUpdatedAt(now);
                waybillMapper.insert(waybill);

                insertTrace(waybill.getId(), now.truncatedTo(ChronoUnit.SECONDS), TrackState.COLLECTED,
                        TrackState.COLLECTED.defaultContext(), now);
                return Optional.ofNullable(waybillMapper.selectById(waybill.getId())).orElseThrow();
            });
        } catch (DuplicateKeyException e) {
            // 并发创建同一个运单：用先建好的那条
            return Optional.ofNullable(waybillMapper.selectByComAndNum(com, num)).orElseThrow();
        }
    }

    @Override
    public SubscribeOutcome subscribe(String com, String num, String callbackUrl, String salt, String resultv2, String phone) {
        long id = findOrCreate(com, num).getId();
        return tx.execute(status -> {
            Waybill waybill = Optional.ofNullable(waybillMapper.selectByIdForUpdate(id)).orElseThrow();
            if (Boolean.TRUE.equals(waybill.getSubscribed()) && !waybill.finished()) {
                return SubscribeOutcome.DUPLICATE;
            }
            waybillMapper.updateSubscription(id, callbackUrl, salt, resultv2, phone, LocalDateTime.now(clock));
            Waybill updated = Optional.ofNullable(waybillMapper.selectById(id)).orElseThrow();
            pushService.enqueue(updated, traceMapper.selectByWaybillIdDesc(id), PushService.TRIGGER_SUBSCRIBE,
                    updated.getMonitorStatus());
            return SubscribeOutcome.ACCEPTED;
        });
    }

    @Override
    public int advanceDue() {
        int advanced = 0;
        for (Long id : waybillMapper.selectDueForAdvance(Waybill.MONITOR_POLLING, LocalDateTime.now(clock), ADVANCE_BATCH)) {
            Boolean done = tx.execute(status -> {
                Waybill waybill = waybillMapper.selectByIdForUpdate(id);
                LocalDateTime now = LocalDateTime.now(clock);
                if (waybill == null || !Boolean.TRUE.equals(waybill.getAutoAdvance()) || waybill.finished()
                        || waybill.getNextAdvanceAt() == null || waybill.getNextAdvanceAt().isAfter(now)) {
                    return false;
                }
                Optional<TrackState> next = waybill.resolveState().nextAuto();
                if (next.isEmpty()) {
                    waybillMapper.updateAutoAdvance(id, false, null, now);
                    return false;
                }
                apply(waybill, next.get(), null, PushService.TRIGGER_AUTO);
                return true;
            });
            if (Boolean.TRUE.equals(done)) {
                advanced++;
            }
        }
        return advanced;
    }

    @Override
    public Optional<AdvanceResultBO> advance(long id, TrackState target, String context) {
        return Optional.ofNullable(tx.execute(status -> {
            Waybill waybill = waybillMapper.selectByIdForUpdate(id);
            if (waybill == null || waybill.finished()) {
                return null;
            }
            return apply(waybill, target, context, PushService.TRIGGER_MANUAL);
        }));
    }

    @Override
    public boolean setAutoAdvance(long id, boolean enabled) {
        return Boolean.TRUE.equals(tx.execute(status -> {
            Waybill waybill = waybillMapper.selectByIdForUpdate(id);
            if (waybill == null) {
                return false;
            }
            LocalDateTime now = LocalDateTime.now(clock);
            if (!enabled) {
                waybillMapper.updateAutoAdvance(id, false, null, now);
                return true;
            }
            if (waybill.finished() || waybill.resolveState().nextAuto().isEmpty()) {
                return false;
            }
            waybillMapper.updateAutoAdvance(id, true, now.plus(properties.advanceInterval()), now);
            return true;
        }));
    }

    @Override
    public Optional<Long> resend(long id) {
        return Optional.ofNullable(tx.execute(status -> {
            Waybill waybill = waybillMapper.selectByIdForUpdate(id);
            if (waybill == null || !Boolean.TRUE.equals(waybill.getSubscribed())) {
                return null;
            }
            return pushService.enqueue(waybill, traceMapper.selectByWaybillIdDesc(id), PushService.TRIGGER_RESEND, "updateall");
        }));
    }

    @Override
    public List<WaybillRspDTO> recent(String keyword, int limit) {
        return selectRecent(keyword, limit).stream().map(WaybillConvert::toRsp).toList();
    }

    @Override
    public Optional<Long> findId(String com, String num) {
        Waybill waybill = waybillMapper.selectByComAndNum(com, num);
        return waybill == null ? Optional.empty() : Optional.of(waybill.getId());
    }

    @Override
    public Optional<WaybillDetailRspDTO> findDetail(String com, String num) {
        Waybill waybill = waybillMapper.selectByComAndNum(com, num);
        return waybill == null ? Optional.empty() : Optional.of(detailOf(waybill));
    }

    @Override
    public Optional<WaybillDetailRspDTO> findDetail(long id) {
        Waybill waybill = waybillMapper.selectById(id);
        return waybill == null ? Optional.empty() : Optional.of(detailOf(waybill));
    }

    @Override
    public List<WaybillPageBO> recentForPage(String keyword, int limit) {
        return selectRecent(keyword, limit).stream().map(WaybillConvert::toPageBO).toList();
    }

    @Override
    public Optional<WaybillPageDetailBO> findPageDetail(long id) {
        Waybill waybill = waybillMapper.selectById(id);
        if (waybill == null) {
            return Optional.empty();
        }
        List<WaybillTracePageBO> traces = traceMapper.selectByWaybillIdDesc(id).stream()
                .map(WaybillConvert::toTracePageBO).toList();
        List<PushLogDetailBO> logs = pushLogMapper.selectDetailsByWaybillId(id, MAX_LIST_SIZE);
        return Optional.of(new WaybillPageDetailBO(WaybillConvert.toPageBO(waybill), traces, logs));
    }

    private List<Waybill> selectRecent(String keyword, int limit) {
        String pattern = null;
        if (keyword != null && !keyword.isBlank()) {
            pattern = "%" + keyword.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        }
        return waybillMapper.selectRecent(pattern, Math.clamp(limit, 1, MAX_LIST_SIZE));
    }

    private WaybillDetailRspDTO detailOf(Waybill waybill) {
        long id = waybill.getId();
        List<WaybillTraceRspDTO> traces = traceMapper.selectByWaybillIdDesc(id).stream()
                .map(WaybillConvert::toTraceRsp).toList();
        List<PushTaskRspDTO> tasks = pushTaskMapper.selectByWaybillIdDesc(id, MAX_LIST_SIZE).stream()
                .map(WaybillConvert::toPushTaskRsp).toList();
        List<PushLogRspDTO> logs = pushLogMapper.selectDetailsByWaybillId(id, MAX_LIST_SIZE).stream()
                .map(WaybillConvert::toPushLogRsp).toList();
        return new WaybillDetailRspDTO(WaybillConvert.toRsp(waybill), traces, tasks, logs);
    }

    private AdvanceResultBO apply(Waybill waybill, TrackState target, String context, String trigger) {
        LocalDateTime now = LocalDateTime.now(clock);
        List<WaybillTrace> existing = traceMapper.selectByWaybillIdDesc(waybill.getId());
        // 轨迹时间精确到秒；同一秒内连续推进时往后错一秒，保证时间严格递增
        LocalDateTime traceTime = now.truncatedTo(ChronoUnit.SECONDS);
        if (!existing.isEmpty() && !traceTime.isAfter(existing.getFirst().getTraceTime())) {
            traceTime = existing.getFirst().getTraceTime().plusSeconds(1);
        }
        String text = context == null || context.isBlank() ? target.defaultContext() : context.trim();
        if (text.length() > MAX_CONTEXT_LENGTH) {
            text = text.substring(0, MAX_CONTEXT_LENGTH);
        }
        insertTrace(waybill.getId(), traceTime, target, text, now);

        boolean auto = Boolean.TRUE.equals(waybill.getAutoAdvance()) && !target.terminal() && target.nextAuto().isPresent();
        String monitor = target.terminal() ? Waybill.MONITOR_SHUTDOWN : Waybill.MONITOR_POLLING;
        waybillMapper.updateState(waybill.getId(), target.code(), monitor, auto,
                auto ? now.plus(properties.advanceInterval()) : null, now);

        Waybill updated = Optional.ofNullable(waybillMapper.selectById(waybill.getId())).orElseThrow();
        Long taskId = null;
        if (Boolean.TRUE.equals(updated.getSubscribed())) {
            taskId = pushService.enqueue(updated, traceMapper.selectByWaybillIdDesc(waybill.getId()), trigger, monitor);
        }
        return new AdvanceResultBO(updated.getId(), taskId);
    }

    private void insertTrace(long waybillId, LocalDateTime traceTime, TrackState state, String context, LocalDateTime now) {
        WaybillTrace trace = new WaybillTrace();
        trace.setWaybillId(waybillId);
        trace.setTraceTime(traceTime);
        trace.setStateCode(state.code());
        trace.setContext(context);
        trace.setCreatedAt(now);
        traceMapper.insert(trace);
    }
}
