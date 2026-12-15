package com.chainstore.mock.logistics;

import com.chainstore.mock.logistics.WaybillStore.Trace;
import com.chainstore.mock.logistics.WaybillStore.Waybill;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 运单的生命周期：创建（已揽收）→ 自动或手动推进 → 签收 / 退签后结束。
 *
 * <p>每次推进追加一条轨迹；运单已订阅时同时生成一条推送任务（全量轨迹）。
 */
@Component
public class WaybillService {

    private static final int MAX_CONTEXT_LENGTH = 500;
    private static final int ADVANCE_BATCH = 200;

    private final WaybillStore store;
    private final PushService pushes;
    private final LogisticsProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;

    public WaybillService(WaybillStore store, PushService pushes, LogisticsProperties properties, TransactionTemplate tx,
            Clock clock) {
        this.store = store;
        this.pushes = pushes;
        this.properties = properties;
        this.tx = tx;
        this.clock = clock;
    }

    public enum SubscribeOutcome {
        ACCEPTED, DUPLICATE
    }

    /** @param pushTaskId 这次操作生成的推送任务；运单未订阅时为 null */
    public record Advanced(Waybill waybill, Long pushTaskId) {
    }

    /** 查运单；不存在就新建，带一条「已揽收」轨迹。 */
    public Waybill findOrCreate(String com, String num) {
        Optional<Waybill> existing = store.find(com, num);
        if (existing.isPresent()) {
            return existing.get();
        }
        try {
            return tx.execute(status -> {
                LocalDateTime now = LocalDateTime.now(clock);
                boolean auto = properties.autoAdvance();
                long id = store.insertWaybill(com, num, TrackState.COLLECTED, auto,
                        auto ? now.plus(properties.advanceInterval()) : null, now);
                store.insertTrace(id, now.truncatedTo(ChronoUnit.SECONDS), TrackState.COLLECTED,
                        TrackState.COLLECTED.defaultContext(), now);
                return store.find(id).orElseThrow();
            });
        } catch (DuplicateKeyException e) {
            // 并发创建同一个运单：用先建好的那条
            return store.find(com, num).orElseThrow();
        }
    }

    /** 订阅：记下回调地址和 salt，并马上推送一次当前的全量轨迹。同一运单还在监控中时再次订阅算重复。 */
    public SubscribeOutcome subscribe(String com, String num, String callbackUrl, String salt, String resultv2, String phone) {
        long id = findOrCreate(com, num).id();
        return tx.execute(status -> {
            Waybill waybill = store.lock(id).orElseThrow();
            if (waybill.subscribed() && !waybill.finished()) {
                return SubscribeOutcome.DUPLICATE;
            }
            store.updateSubscription(id, callbackUrl, salt, resultv2, phone, LocalDateTime.now(clock));
            Waybill updated = store.find(id).orElseThrow();
            pushes.enqueue(updated, store.traces(id), PushService.TRIGGER_SUBSCRIBE, updated.monitorStatus());
            return SubscribeOutcome.ACCEPTED;
        });
    }

    /** 自动推进所有到期的运单（每个运单一次只走一步），返回推进的条数。 */
    public int advanceDue() {
        int advanced = 0;
        for (Long id : store.dueForAdvance(LocalDateTime.now(clock), ADVANCE_BATCH)) {
            Boolean done = tx.execute(status -> {
                Waybill waybill = store.lock(id).orElse(null);
                LocalDateTime now = LocalDateTime.now(clock);
                if (waybill == null || !waybill.autoAdvance() || waybill.finished()
                        || waybill.nextAdvanceAt() == null || waybill.nextAdvanceAt().isAfter(now)) {
                    return false;
                }
                Optional<TrackState> next = waybill.state().nextAuto();
                if (next.isEmpty()) {
                    store.updateAutoAdvance(id, false, null, now);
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

    /**
     * 手动推进到任意状态。推进到自动序列里的状态时，自动推进（如果开着）从这个状态接着走；
     * 推进到疑难、退回、转投时自动推进关闭；签收、退签、拒签后运单结束。
     *
     * @param context 轨迹内容；为空时用这个状态的默认文案
     * @return 运单不存在或已结束时为空
     */
    public Optional<Advanced> advance(long id, TrackState target, String context) {
        return Optional.ofNullable(tx.execute(status -> {
            Waybill waybill = store.lock(id).orElse(null);
            if (waybill == null || waybill.finished()) {
                return null;
            }
            return apply(waybill, target, context, PushService.TRIGGER_MANUAL);
        }));
    }

    /** 打开或关闭自动推进。当前状态不在自动序列里（疑难、退回、转投）或运单已结束时不能打开。 */
    public boolean setAutoAdvance(long id, boolean enabled) {
        return Boolean.TRUE.equals(tx.execute(status -> {
            Waybill waybill = store.lock(id).orElse(null);
            if (waybill == null) {
                return false;
            }
            LocalDateTime now = LocalDateTime.now(clock);
            if (!enabled) {
                store.updateAutoAdvance(id, false, null, now);
                return true;
            }
            if (waybill.finished() || waybill.state().nextAuto().isEmpty()) {
                return false;
            }
            store.updateAutoAdvance(id, true, now.plus(properties.advanceInterval()), now);
            return true;
        }));
    }

    /** 重发推送：把当前的全量轨迹再推一次，监控状态为 updateall。@return 推送任务 ID；运单不存在或未订阅时为空 */
    public Optional<Long> resend(long id) {
        return Optional.ofNullable(tx.execute(status -> {
            Waybill waybill = store.lock(id).orElse(null);
            if (waybill == null || !waybill.subscribed()) {
                return null;
            }
            return pushes.enqueue(waybill, store.traces(id), PushService.TRIGGER_RESEND, "updateall");
        }));
    }

    private Advanced apply(Waybill waybill, TrackState target, String context, String trigger) {
        LocalDateTime now = LocalDateTime.now(clock);
        List<Trace> existing = store.traces(waybill.id());
        // 轨迹时间精确到秒；同一秒内连续推进时往后错一秒，保证时间严格递增
        LocalDateTime traceTime = now.truncatedTo(ChronoUnit.SECONDS);
        if (!existing.isEmpty() && !traceTime.isAfter(existing.getFirst().traceTime())) {
            traceTime = existing.getFirst().traceTime().plusSeconds(1);
        }
        String text = context == null || context.isBlank() ? target.defaultContext() : context.trim();
        if (text.length() > MAX_CONTEXT_LENGTH) {
            text = text.substring(0, MAX_CONTEXT_LENGTH);
        }
        store.insertTrace(waybill.id(), traceTime, target, text, now);

        boolean auto = waybill.autoAdvance() && !target.terminal() && target.nextAuto().isPresent();
        String monitor = target.terminal() ? WaybillStore.MONITOR_SHUTDOWN : WaybillStore.MONITOR_POLLING;
        store.updateState(waybill.id(), target, monitor, auto, auto ? now.plus(properties.advanceInterval()) : null, now);

        Waybill updated = store.find(waybill.id()).orElseThrow();
        Long taskId = null;
        if (updated.subscribed()) {
            taskId = pushes.enqueue(updated, store.traces(waybill.id()), trigger, monitor);
        }
        return new Advanced(updated, taskId);
    }
}
