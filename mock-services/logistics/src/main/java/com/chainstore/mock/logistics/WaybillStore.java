package com.chainstore.mock.logistics;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

/** 运单、轨迹、推送任务、推送记录的读写。 */
@Component
public class WaybillStore {

    public static final int MAX_LIST_SIZE = 200;

    public static final String MONITOR_POLLING = "polling";
    public static final String MONITOR_SHUTDOWN = "shutdown";

    public static final String TASK_PENDING = "PENDING";
    public static final String TASK_SENDING = "SENDING";
    public static final String TASK_SUCCESS = "SUCCESS";
    public static final String TASK_ABANDONED = "ABANDONED";
    public static final String TASK_SUPERSEDED = "SUPERSEDED";

    private static final String WAYBILL_COLUMNS = "id, com, num, state_code, monitor_status, auto_advance, next_advance_at, "
            + "subscribed, callback_url, salt, resultv2, phone, subscribed_at, created_at, updated_at";
    private static final String TASK_COLUMNS = "id, waybill_id, trigger_type, callback_url, param, sign, status, attempts, "
            + "next_attempt_at, created_at";

    private final JdbcClient jdbc;

    public WaybillStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Waybill(long id, String com, String num, String stateCode, String monitorStatus, boolean autoAdvance,
            LocalDateTime nextAdvanceAt, boolean subscribed, String callbackUrl, String salt, String resultv2, String phone,
            LocalDateTime subscribedAt, LocalDateTime createdAt, LocalDateTime updatedAt) {

        public TrackState state() {
            return TrackState.ofCode(stateCode).orElseThrow(() -> new IllegalStateException("未知状态 " + stateCode));
        }

        public boolean finished() {
            return MONITOR_SHUTDOWN.equals(monitorStatus);
        }
    }

    public record Trace(long id, long waybillId, LocalDateTime traceTime, String stateCode, String context) {

        public TrackState state() {
            return TrackState.ofCode(stateCode).orElseThrow(() -> new IllegalStateException("未知状态 " + stateCode));
        }
    }

    public record PushTask(long id, long waybillId, String triggerType, String callbackUrl, String param, String sign,
            String status, int attempts, LocalDateTime nextAttemptAt, LocalDateTime createdAt) {
    }

    public record PushLog(long id, long taskId, long waybillId, String triggerType, String taskStatus, int attempt,
            boolean success, Integer httpStatus, String responseBody, String error, LocalDateTime createdAt) {
    }

    // ---------- 运单 ----------

    public long insertWaybill(String com, String num, TrackState state, boolean autoAdvance, LocalDateTime nextAdvanceAt,
            LocalDateTime now) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO waybill (com, num, state_code, monitor_status, auto_advance, next_advance_at, created_at, updated_at)
                VALUES (:com, :num, :state, :monitor, :auto, :next, :now, :now)
                """)
                .param("com", com).param("num", num).param("state", state.code()).param("monitor", MONITOR_POLLING)
                .param("auto", autoAdvance).param("next", nextAdvanceAt).param("now", now)
                .update(keys, "id");
        return keys.getKey().longValue();
    }

    public Optional<Waybill> find(String com, String num) {
        return jdbc.sql("SELECT " + WAYBILL_COLUMNS + " FROM waybill WHERE com = :com AND num = :num")
                .param("com", com).param("num", num).query(WaybillStore::waybill).optional();
    }

    public Optional<Waybill> find(long id) {
        return jdbc.sql("SELECT " + WAYBILL_COLUMNS + " FROM waybill WHERE id = :id")
                .param("id", id).query(WaybillStore::waybill).optional();
    }

    /** 加行锁读取，必须在事务里调用。 */
    public Optional<Waybill> lock(long id) {
        return jdbc.sql("SELECT " + WAYBILL_COLUMNS + " FROM waybill WHERE id = :id FOR UPDATE")
                .param("id", id).query(WaybillStore::waybill).optional();
    }

    /** 最近更新的运单在前，最多 {@link #MAX_LIST_SIZE} 条；keyword 不为空时按单号模糊筛选。 */
    public List<Waybill> recent(String keyword, int limit) {
        boolean filtered = keyword != null && !keyword.isBlank();
        JdbcClient.StatementSpec spec = jdbc.sql("SELECT " + WAYBILL_COLUMNS + " FROM waybill "
                        + (filtered ? "WHERE num LIKE :keyword " : "") + "ORDER BY updated_at DESC, id DESC LIMIT :size")
                .param("size", Math.clamp(limit, 1, MAX_LIST_SIZE));
        if (filtered) {
            spec = spec.param("keyword", "%" + keyword.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        return spec.query(WaybillStore::waybill).list();
    }

    public List<Long> dueForAdvance(LocalDateTime now, int limit) {
        return jdbc.sql("""
                SELECT id FROM waybill
                WHERE auto_advance = 1 AND monitor_status = :monitor AND next_advance_at <= :now
                ORDER BY next_advance_at LIMIT :size
                """)
                .param("monitor", MONITOR_POLLING).param("now", now).param("size", limit).query(Long.class).list();
    }

    public void updateState(long id, TrackState state, String monitorStatus, boolean autoAdvance, LocalDateTime nextAdvanceAt,
            LocalDateTime now) {
        jdbc.sql("""
                UPDATE waybill SET state_code = :state, monitor_status = :monitor, auto_advance = :auto,
                       next_advance_at = :next, updated_at = :now
                WHERE id = :id
                """)
                .param("state", state.code()).param("monitor", monitorStatus).param("auto", autoAdvance)
                .param("next", nextAdvanceAt).param("now", now).param("id", id).update();
    }

    public void updateAutoAdvance(long id, boolean autoAdvance, LocalDateTime nextAdvanceAt, LocalDateTime now) {
        jdbc.sql("UPDATE waybill SET auto_advance = :auto, next_advance_at = :next, updated_at = :now WHERE id = :id")
                .param("auto", autoAdvance).param("next", nextAdvanceAt).param("now", now).param("id", id).update();
    }

    public void updateSubscription(long id, String callbackUrl, String salt, String resultv2, String phone, LocalDateTime now) {
        jdbc.sql("""
                UPDATE waybill SET subscribed = 1, callback_url = :url, salt = :salt, resultv2 = :resultv2, phone = :phone,
                       subscribed_at = :now, updated_at = :now
                WHERE id = :id
                """)
                .param("url", callbackUrl).param("salt", salt).param("resultv2", resultv2).param("phone", phone)
                .param("now", now).param("id", id).update();
    }

    // ---------- 轨迹 ----------

    public void insertTrace(long waybillId, LocalDateTime traceTime, TrackState state, String context, LocalDateTime now) {
        jdbc.sql("""
                INSERT INTO waybill_trace (waybill_id, trace_time, state_code, context, created_at)
                VALUES (:waybillId, :time, :state, :context, :now)
                """)
                .param("waybillId", waybillId).param("time", traceTime).param("state", state.code())
                .param("context", context).param("now", now).update();
    }

    /** 全量轨迹，最新的在最前。 */
    public List<Trace> traces(long waybillId) {
        return jdbc.sql("SELECT id, waybill_id, trace_time, state_code, context FROM waybill_trace "
                        + "WHERE waybill_id = :waybillId ORDER BY id DESC")
                .param("waybillId", waybillId)
                .query((rs, i) -> new Trace(rs.getLong("id"), rs.getLong("waybill_id"),
                        rs.getObject("trace_time", LocalDateTime.class), rs.getString("state_code"), rs.getString("context")))
                .list();
    }

    // ---------- 推送 ----------

    /** 每次推送都是全量轨迹，新的推送产生后，还没推成功的旧推送就没有意义了。 */
    public void supersedePending(long waybillId, LocalDateTime now) {
        jdbc.sql("UPDATE push_task SET status = :superseded, updated_at = :now WHERE waybill_id = :waybillId AND status = :pending")
                .param("superseded", TASK_SUPERSEDED).param("now", now).param("waybillId", waybillId)
                .param("pending", TASK_PENDING).update();
    }

    public long insertTask(long waybillId, String triggerType, String callbackUrl, String param, String sign, LocalDateTime now) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO push_task (waybill_id, trigger_type, callback_url, param, sign, status, attempts, next_attempt_at,
                                       created_at, updated_at)
                VALUES (:waybillId, :trigger, :url, :param, :sign, :status, 0, :now, :now, :now)
                """)
                .param("waybillId", waybillId).param("trigger", triggerType).param("url", callbackUrl).param("param", param)
                .param("sign", sign).param("status", TASK_PENDING).param("now", now)
                .update(keys, "id");
        return keys.getKey().longValue();
    }

    public List<Long> dueTasks(LocalDateTime now, int limit) {
        return jdbc.sql("SELECT id FROM push_task WHERE status = :pending AND next_attempt_at <= :now ORDER BY id LIMIT :size")
                .param("pending", TASK_PENDING).param("now", now).param("size", limit).query(Long.class).list();
    }

    /** 抢占一个待推送任务（PENDING → SENDING）；抢到才能发，避免定时任务和页面操作同时推送同一条。 */
    public boolean claimTask(long taskId, LocalDateTime now) {
        return jdbc.sql("UPDATE push_task SET status = :sending, updated_at = :now WHERE id = :id AND status = :pending")
                .param("sending", TASK_SENDING).param("now", now).param("id", taskId).param("pending", TASK_PENDING)
                .update() == 1;
    }

    public Optional<PushTask> task(long taskId) {
        return jdbc.sql("SELECT " + TASK_COLUMNS + " FROM push_task WHERE id = :id").param("id", taskId)
                .query(WaybillStore::task).optional();
    }

    public List<PushTask> tasks(long waybillId) {
        return jdbc.sql("SELECT " + TASK_COLUMNS + " FROM push_task WHERE waybill_id = :waybillId ORDER BY id DESC LIMIT :size")
                .param("waybillId", waybillId).param("size", MAX_LIST_SIZE).query(WaybillStore::task).list();
    }

    /** 一次推送请求结束：只在任务仍是 SENDING 时更新（期间被新推送取代的保持 SUPERSEDED）。 */
    public void finishAttempt(long taskId, String status, int attempts, LocalDateTime nextAttemptAt, LocalDateTime now) {
        jdbc.sql("""
                UPDATE push_task SET status = :status, attempts = :attempts, next_attempt_at = :next, updated_at = :now
                WHERE id = :id AND status = :sending
                """)
                .param("status", status).param("attempts", attempts).param("next", nextAttemptAt).param("now", now)
                .param("id", taskId).param("sending", TASK_SENDING).update();
    }

    /** 服务重启时把上次没发完的任务放回待推送。 */
    public int releaseSending(LocalDateTime now) {
        return jdbc.sql("UPDATE push_task SET status = :pending, updated_at = :now WHERE status = :sending")
                .param("pending", TASK_PENDING).param("now", now).param("sending", TASK_SENDING).update();
    }

    public void insertLog(long taskId, long waybillId, int attempt, boolean success, Integer httpStatus, String responseBody,
            String error, LocalDateTime now) {
        jdbc.sql("""
                INSERT INTO push_log (task_id, waybill_id, attempt, success, http_status, response_body, error, created_at)
                VALUES (:taskId, :waybillId, :attempt, :success, :httpStatus, :body, :error, :now)
                """)
                .param("taskId", taskId).param("waybillId", waybillId).param("attempt", attempt).param("success", success)
                .param("httpStatus", httpStatus).param("body", truncate(responseBody, 1000)).param("error", truncate(error, 500))
                .param("now", now).update();
    }

    /** 推送记录，最新的在最前。 */
    public List<PushLog> logs(long waybillId) {
        return jdbc.sql("""
                SELECT l.id, l.task_id, l.waybill_id, t.trigger_type, t.status AS task_status, l.attempt, l.success,
                       l.http_status, l.response_body, l.error, l.created_at
                FROM push_log l JOIN push_task t ON t.id = l.task_id
                WHERE l.waybill_id = :waybillId ORDER BY l.id DESC LIMIT :size
                """)
                .param("waybillId", waybillId).param("size", MAX_LIST_SIZE)
                .query((rs, i) -> new PushLog(rs.getLong("id"), rs.getLong("task_id"), rs.getLong("waybill_id"),
                        rs.getString("trigger_type"), rs.getString("task_status"), rs.getInt("attempt"),
                        rs.getBoolean("success"), rs.getObject("http_status", Integer.class), rs.getString("response_body"),
                        rs.getString("error"), rs.getObject("created_at", LocalDateTime.class)))
                .list();
    }

    private static Waybill waybill(ResultSet rs, int row) throws SQLException {
        return new Waybill(rs.getLong("id"), rs.getString("com"), rs.getString("num"), rs.getString("state_code"),
                rs.getString("monitor_status"), rs.getBoolean("auto_advance"),
                rs.getObject("next_advance_at", LocalDateTime.class), rs.getBoolean("subscribed"),
                rs.getString("callback_url"), rs.getString("salt"), rs.getString("resultv2"), rs.getString("phone"),
                rs.getObject("subscribed_at", LocalDateTime.class), rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class));
    }

    private static PushTask task(ResultSet rs, int row) throws SQLException {
        return new PushTask(rs.getLong("id"), rs.getLong("waybill_id"), rs.getString("trigger_type"),
                rs.getString("callback_url"), rs.getString("param"), rs.getString("sign"), rs.getString("status"),
                rs.getInt("attempts"), rs.getObject("next_attempt_at", LocalDateTime.class),
                rs.getObject("created_at", LocalDateTime.class));
    }

    private static String truncate(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max);
    }
}
