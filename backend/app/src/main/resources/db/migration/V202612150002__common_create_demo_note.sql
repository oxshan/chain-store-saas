-- 示例表（商户业务表：带 merchant_id，且是业务索引的第一列）。仅用于地基的示例接口与隔离测试，后续可删除。
CREATE TABLE sys_demo_note (
    id           BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id  BIGINT      NOT NULL COMMENT '商户 ID',
    title        VARCHAR(64) NOT NULL COMMENT '标题',
    status       VARCHAR(32) NOT NULL COMMENT 'DRAFT / PUBLISHED',
    price_amount BIGINT      NOT NULL COMMENT '价格，单位分',
    created_at   DATETIME(3) NOT NULL,
    updated_at   DATETIME(3) NOT NULL,
    created_by   BIGINT      NULL,
    updated_by   BIGINT      NULL,
    deleted      TINYINT(1)  NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_title (merchant_id, title),
    KEY idx_merchant_status (merchant_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '示例表';
