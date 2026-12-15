-- M2 门店与库存点（data-model「M2」）的最小子集：F1 审核通过时创建默认门店用；自提时段等表由 F3 新增。

CREATE TABLE store_location (
    id              BIGINT        NOT NULL COMMENT '雪花 ID',
    merchant_id     BIGINT        NOT NULL COMMENT '商户',
    type            VARCHAR(32)   NOT NULL COMMENT 'STORE / WAREHOUSE',
    is_hq_warehouse TINYINT(1)    NOT NULL DEFAULT 0 COMMENT '共享库存模式下的总部仓',
    name            VARCHAR(64)   NOT NULL COMMENT '名称',
    code            VARCHAR(32)   NOT NULL COMMENT '编码，商户内唯一',
    province_code   VARCHAR(12)   NULL,
    city_code       VARCHAR(12)   NULL,
    district_code   VARCHAR(12)   NULL,
    address         VARCHAR(255)  NULL COMMENT '详细地址',
    lat             DECIMAL(10,7) NULL,
    lng             DECIMAL(10,7) NULL,
    phone           VARCHAR(20)   NULL,
    business_hours  JSON          NULL COMMENT '[{"weekday":1,"open":"09:00","close":"21:00"}]',
    pickup_enabled  TINYINT(1)    NOT NULL DEFAULT 0 COMMENT '是否支持自提；仓库固定 0',
    status          VARCHAR(32)   NOT NULL COMMENT 'ACTIVE / DISABLED',
    created_at   DATETIME(3)  NOT NULL,
    updated_at   DATETIME(3)  NOT NULL,
    created_by   BIGINT       NULL,
    updated_by   BIGINT       NULL,
    deleted      TINYINT(1)   NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_code (merchant_id, code),
    KEY idx_merchant_status (merchant_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '库存点（门店 / 仓库）';

CREATE TABLE store_branch_relation (
    id                BIGINT       NOT NULL COMMENT '雪花 ID',
    merchant_id       BIGINT       NOT NULL COMMENT '商户即总部',
    branch_id         BIGINT       NOT NULL COMMENT '分店（store_location.id）',
    parent_id         BIGINT       NOT NULL DEFAULT 0 COMMENT '上级节点，0 = 直属总部',
    path              VARCHAR(255) NOT NULL COMMENT '祖先路径，如 /0/',
    relation_type     VARCHAR(32)  NOT NULL COMMENT 'DIRECT / FRANCHISE',
    product_sync_mode VARCHAR(32)  NOT NULL COMMENT 'AUTO / MANUAL',
    status            VARCHAR(32)  NOT NULL COMMENT 'ACTIVE / DETACHED',
    joined_at         DATETIME(3)  NOT NULL,
    created_at   DATETIME(3)  NOT NULL,
    updated_at   DATETIME(3)  NOT NULL,
    created_by   BIGINT       NULL,
    updated_by   BIGINT       NULL,
    deleted      TINYINT(1)   NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_branch (merchant_id, branch_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '总分关系';
