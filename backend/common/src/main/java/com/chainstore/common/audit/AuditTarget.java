package com.chainstore.common.audit;

/** 审计对象：类型 + ID。 */
public record AuditTarget(String type, long id) {
}
