-- 审计日志（data-model「通用」）。平台操作 merchant_id 为 NULL；流水类表，不做逻辑删除。
CREATE TABLE sys_audit_log (
    id          BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id BIGINT      NULL COMMENT '商户；平台操作为 NULL',
    actor_type  VARCHAR(32) NOT NULL COMMENT 'PLATFORM / STAFF / CUSTOMER / SYSTEM',
    actor_id    BIGINT      NULL COMMENT '操作人；系统任务为 NULL',
    action      VARCHAR(64) NOT NULL COMMENT '动作，大写字符串',
    target_type VARCHAR(64) NOT NULL COMMENT '对象类型',
    target_id   BIGINT      NOT NULL COMMENT '对象 ID',
    detail      JSON        NULL COMMENT '变更详情',
    ip          VARCHAR(64) NULL COMMENT '操作 IP',
    created_at  DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_merchant_target (merchant_id, target_type, target_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '审计日志';
