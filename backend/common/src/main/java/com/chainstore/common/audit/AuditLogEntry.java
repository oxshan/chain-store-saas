package com.chainstore.common.audit;

import java.time.LocalDateTime;

/**
 * 一条审计日志。
 *
 * @param actorId 操作人 ID；系统任务为 null
 * @param detail  变更详情（JSON 文本）；可为 null
 */
public record AuditLogEntry(
        long id,
        AuditActorType actorType,
        Long actorId,
        String action,
        String targetType,
        long targetId,
        String detail,
        LocalDateTime createdAt) {
}
