-- M1 账号（data-model「M1」）：员工可访问的库存点（all_locations = 0 时生效）。
-- 纯关联表：调整员工门店时整组删除重建（物理删除），所以没有 deleted 列，避免逻辑删除的行挡住唯一索引。
CREATE TABLE auth_staff_location_relation (
    id           BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id  BIGINT      NOT NULL COMMENT '商户',
    staff_id     BIGINT      NOT NULL COMMENT 'auth_merchant_staff.id',
    location_id  BIGINT      NOT NULL COMMENT 'store_location.id',
    created_at   DATETIME(3) NOT NULL,
    updated_at   DATETIME(3) NOT NULL,
    created_by   BIGINT      NULL,
    updated_by   BIGINT      NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_staff_location (merchant_id, staff_id, location_id),
    KEY idx_merchant_location (merchant_id, location_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '员工可访问的库存点';
