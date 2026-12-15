-- 本地消息表（data-model「通用 sys_」）：与业务同事务写入，由投递器发到 RocketMQ 后标记。
-- merchant_id 可空，不在多租户插件的管理范围内（读写走 JdbcClient，不经过 MyBatis）。
CREATE TABLE sys_mq_outbox (
    id          BIGINT       NOT NULL COMMENT '雪花 ID',
    merchant_id BIGINT       NULL COMMENT '商户 ID，平台级消息为空',
    topic       VARCHAR(64)  NOT NULL COMMENT '主题',
    tag         VARCHAR(64)  NULL COMMENT '标签',
    msg_key     VARCHAR(64)  NOT NULL COMMENT '业务唯一键',
    payload     JSON         NOT NULL COMMENT '消息体',
    deliver_at  DATETIME(3)  NULL COMMENT '延时消息的期望投递时间，空 = 尽快',
    status      VARCHAR(32)  NOT NULL COMMENT 'PENDING / SENT / FAILED',
    retry_count INT          NOT NULL DEFAULT 0 COMMENT '已重试次数',
    created_at  DATETIME(3)  NOT NULL,
    updated_at  DATETIME(3)  NOT NULL,
    created_by  BIGINT       NULL,
    updated_by  BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_msg_key (msg_key),
    KEY idx_status_deliver_at (status, deliver_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '本地消息表';
