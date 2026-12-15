-- 库存与库存流水（data-model M4，商户业务表）。
CREATE TABLE inv_sku_stock (
    id             BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id    BIGINT      NOT NULL COMMENT '商户 ID',
    location_id    BIGINT      NOT NULL COMMENT '库存点 ID（门店或总部仓）',
    sku_id         BIGINT      NOT NULL COMMENT 'SKU ID（独立库存为副本 SKU，共享库存为总部 SKU）',
    available      INT         NOT NULL DEFAULT 0 COMMENT '可售库存',
    warn_threshold INT         NOT NULL DEFAULT 0 COMMENT '预警值（0 表示关闭预警）',
    version        INT         NOT NULL DEFAULT 0 COMMENT '乐观锁',
    created_at     DATETIME(3) NOT NULL,
    updated_at     DATETIME(3) NOT NULL,
    created_by     BIGINT      NULL,
    updated_by     BIGINT      NULL,
    deleted        TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_location_sku (merchant_id, location_id, sku_id),
    KEY idx_merchant_location_available (merchant_id, location_id, available),
    CONSTRAINT chk_inv_sku_stock_available_non_negative CHECK (available >= 0),
    CONSTRAINT chk_inv_sku_stock_warn_non_negative CHECK (warn_threshold >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '库存点 SKU 库存';

CREATE TABLE inv_stock_ledger (
    id            BIGINT       NOT NULL COMMENT '雪花 ID',
    merchant_id   BIGINT       NOT NULL COMMENT '商户 ID',
    location_id   BIGINT       NOT NULL COMMENT '库存点 ID',
    sku_id        BIGINT       NOT NULL COMMENT 'SKU ID',
    change_qty    INT          NOT NULL COMMENT '变动数量（正入负出）',
    balance_after INT          NOT NULL COMMENT '变动后可售余额',
    biz_type      VARCHAR(32)  NOT NULL COMMENT 'ORDER_DEDUCT / ORDER_CANCEL_RETURN / REFUND_RETURN / MANUAL_IN / MANUAL_OUT',
    biz_no        VARCHAR(64)  NOT NULL COMMENT '业务单号（订单号 / 售后单号 / 手工单号）',
    reason        VARCHAR(255) NULL COMMENT '变动原因',
    operator_id   BIGINT       NULL COMMENT '操作员工 ID（系统操作为 NULL）',
    created_at    DATETIME(3)  NOT NULL,
    updated_at    DATETIME(3)  NOT NULL,
    created_by    BIGINT       NULL,
    updated_by    BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_biz_sku (merchant_id, biz_type, biz_no, sku_id),
    KEY idx_merchant_loc_sku_created (merchant_id, location_id, sku_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '库存流水（不可删改）';
