-- 短信通知记录（data-model「通用 sys_」，F19）。merchant_id 可空，在多租户插件忽略清单内，由实体显式写入。
-- 按 event_id 唯一索引保证消费幂等。
CREATE TABLE sys_notification_log (
    id             BIGINT       NOT NULL COMMENT '雪花 ID',
    event_id       VARCHAR(64)  NOT NULL COMMENT '事件唯一 ID（消费幂等键）',
    merchant_id    BIGINT       NULL COMMENT '商户 ID，平台级通知为空',
    receiver_phone VARCHAR(20)  NOT NULL COMMENT '接收人手机号',
    template_code  VARCHAR(64)  NOT NULL COMMENT '短信模板码（SmsTemplate.code）',
    params         JSON         NULL COMMENT '模板参数快照（敏感参数脱敏）',
    status         VARCHAR(16)  NOT NULL COMMENT 'SENT / FAILED / RETRYING',
    retry_count    INT          NOT NULL DEFAULT 0 COMMENT '已失败重试次数',
    fail_reason    VARCHAR(255) NULL COMMENT '最近一次失败原因',
    created_at     DATETIME(3)  NOT NULL,
    updated_at     DATETIME(3)  NOT NULL,
    created_by     BIGINT       NULL,
    updated_by     BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_event_id (event_id),
    KEY idx_merchant_created_at (merchant_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '短信通知记录';
