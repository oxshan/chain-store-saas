-- 商品复制模式：总部商品 ↔ 门店副本关系、同步字段策略、同步任务（data-model M3，商户业务表）。

CREATE TABLE prd_product_relation (
    id                BIGINT       NOT NULL COMMENT '雪花 ID',
    merchant_id       BIGINT       NOT NULL COMMENT '商户 ID',
    hq_product_id     BIGINT       NOT NULL COMMENT '总部商品',
    location_id       BIGINT       NOT NULL COMMENT '分店',
    branch_product_id BIGINT       NOT NULL DEFAULT 0 COMMENT '门店副本；还没复制成功时为 0',
    synced_version    INT          NOT NULL DEFAULT 0 COMMENT '副本已同步到的总部 content_version',
    sync_status       VARCHAR(32)  NOT NULL COMMENT 'SYNCED / PENDING / FAILED',
    overridden_fields JSON         NOT NULL COMMENT '门店改过的字段，如 ["title","sku:<hq_sku_id>:price"]',
    last_synced_at    DATETIME(3)  NULL COMMENT '最近一次同步成功时间',
    fail_reason       VARCHAR(255) NULL COMMENT '最近一次失败原因',
    created_at        DATETIME(3)  NOT NULL,
    updated_at        DATETIME(3)  NOT NULL,
    created_by        BIGINT       NULL,
    updated_by        BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_hq_location (merchant_id, hq_product_id, location_id),
    KEY idx_merchant_location (merchant_id, location_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '总部商品 ↔ 门店副本';

-- 每商户一份。实体统一有雪花主键，用 merchant_id 唯一索引保证一份（data-model 写的是以 merchant_id 为主键）
CREATE TABLE prd_sync_policy (
    id                     BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id            BIGINT      NOT NULL COMMENT '商户 ID',
    branch_editable_fields JSON        NOT NULL COMMENT '门店可改字段，默认 ["price","status"]',
    auto_distribute_new    TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '新建总部商品是否自动下发到全部分店；单店商户固定 1',
    created_at             DATETIME(3) NOT NULL,
    updated_at             DATETIME(3) NOT NULL,
    created_by             BIGINT      NULL,
    updated_by             BIGINT      NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant (merchant_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '商品同步字段策略';

CREATE TABLE prd_sync_task (
    id             BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id    BIGINT      NOT NULL COMMENT '商户 ID',
    task_type      VARCHAR(32) NOT NULL COMMENT 'DISTRIBUTE / UPDATE / FORCE_OVERWRITE / WITHDRAW',
    hq_product_ids JSON        NOT NULL COMMENT '涉及的总部商品',
    location_ids   JSON        NOT NULL COMMENT '目标分店',
    status         VARCHAR(32) NOT NULL COMMENT 'PENDING / RUNNING / SUCCESS / PARTIAL_FAILED / FAILED',
    total          INT         NOT NULL DEFAULT 0 COMMENT '总部商品 × 分店 的组合数',
    success        INT         NOT NULL DEFAULT 0,
    failed         INT         NOT NULL DEFAULT 0,
    operator_id    BIGINT      NULL COMMENT '操作人；自动触发为 NULL',
    finished_at    DATETIME(3) NULL,
    created_at     DATETIME(3) NOT NULL,
    updated_at     DATETIME(3) NOT NULL,
    created_by     BIGINT      NULL,
    updated_by     BIGINT      NULL,
    PRIMARY KEY (id),
    KEY idx_merchant_created (merchant_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '商品同步任务';
