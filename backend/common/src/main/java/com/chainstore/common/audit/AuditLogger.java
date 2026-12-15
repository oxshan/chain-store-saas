package com.chainstore.common.audit;

import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.Realm;
import com.chainstore.common.tenant.MerchantContext;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

/**
 * 审计日志（{@code sys_audit_log}，PRD 第 6 节）：在业务事务里调用，和业务数据一起提交或回滚。
 *
 * <pre>{@code
 * audit.record("MERCHANT_SUSPEND", "MERCHANT", merchantId, Map.of("reason", reason));
 * }</pre>
 *
 * <p>操作人取当前登录用户：平台管理员 → PLATFORM，商户员工 → STAFF，顾客 → CUSTOMER，没有登录用户（定时任务、消息消费）→ SYSTEM。
 * {@code merchant_id} 取当前商户上下文；平台操作没有商户上下文，为 NULL。
 */
public class AuditLogger {

    private static final int MAX_QUERY_ROWS = 200;

    private final JdbcClient jdbc;
    private final SnowflakeIdGenerator ids;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public AuditLogger(JdbcClient jdbc, SnowflakeIdGenerator ids, JsonMapper jsonMapper, Clock clock) {
        this.jdbc = jdbc;
        this.ids = ids;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    /**
     * 记一条审计日志。
     *
     * @param action     动作，大写字符串，例如 {@code MERCHANT_SUSPEND}
     * @param targetType 对象类型，例如 {@code MERCHANT}
     * @param targetId   对象 ID
     * @param detail     变更详情，序列化为 JSON；可为 null。不要放密码、token 等敏感信息
     * @throws IllegalStateException 不在事务里调用
     */
    public void record(String action, String targetType, long targetId, Map<String, ?> detail) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("AuditLogger 必须在业务事务里调用，保证审计日志与业务数据一起提交或回滚");
        }
        LoginUser user = LoginUser.current().orElse(null);
        jdbc.sql("""
                INSERT INTO sys_audit_log
                    (id, merchant_id, actor_type, actor_id, action, target_type, target_id, detail, ip, created_at)
                VALUES (:id, :merchantId, :actorType, :actorId, :action, :targetType, :targetId, :detail, :ip, :now)
                """)
                .param("id", ids.nextId())
                .param("merchantId", MerchantContext.get())
                .param("actorType", actorType(user).name())
                .param("actorId", user == null ? null : user.userId())
                .param("action", action)
                .param("targetType", targetType)
                .param("targetId", targetId)
                .param("detail", detail == null ? null : jsonMapper.writeValueAsString(detail))
                .param("ip", clientIp())
                .param("now", LocalDateTime.now(clock))
                .update();
    }

    /**
     * 平台操作（merchant_id 为 NULL）里针对指定对象的日志，按时间倒序，最多 200 条。平台后台展示用。
     */
    public List<AuditLogEntry> listPlatformLogs(List<AuditTarget> targets) {
        if (targets.isEmpty()) {
            return List.of();
        }
        StringBuilder where = new StringBuilder();
        for (int i = 0; i < targets.size(); i++) {
            where.append(i == 0 ? "" : " OR ").append("(target_type = :t").append(i).append(" AND target_id = :i").append(i).append(")");
        }
        JdbcClient.StatementSpec spec = jdbc.sql("""
                SELECT id, actor_type, actor_id, action, target_type, target_id, detail, created_at
                FROM sys_audit_log
                WHERE merchant_id IS NULL AND (%s)
                ORDER BY created_at DESC, id DESC
                LIMIT %d
                """.formatted(where, MAX_QUERY_ROWS));
        for (int i = 0; i < targets.size(); i++) {
            spec = spec.param("t" + i, targets.get(i).type()).param("i" + i, targets.get(i).id());
        }
        return spec.query((rs, i) -> new AuditLogEntry(
                rs.getLong("id"),
                AuditActorType.valueOf(rs.getString("actor_type")),
                (Long) rs.getObject("actor_id"),
                rs.getString("action"),
                rs.getString("target_type"),
                rs.getLong("target_id"),
                rs.getString("detail"),
                rs.getObject("created_at", LocalDateTime.class))).list();
    }

    private static AuditActorType actorType(LoginUser user) {
        if (user == null) {
            return AuditActorType.SYSTEM;
        }
        return user.realm() == Realm.PLATFORM ? AuditActorType.PLATFORM
                : user.realm() == Realm.MERCHANT ? AuditActorType.STAFF : AuditActorType.CUSTOMER;
    }

    private static String clientIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            return request.getRemoteAddr();
        }
        return null;
    }
}
