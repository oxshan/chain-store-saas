-- M2 自提时段规则、不可预约日期、时段占用计数、时段预约记录（data-model「M2」）。

CREATE TABLE store_pickup_slot_rule (
    id                BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id       BIGINT      NOT NULL COMMENT '商户',
    location_id       BIGINT      NOT NULL COMMENT '门店 ID（store_location.id）',
    weekdays          VARCHAR(16) NOT NULL COMMENT '适用星期，逗号分隔 1..7（1=周一）',
    start_time        TIME        NOT NULL COMMENT '开始时间',
    end_time          TIME        NOT NULL COMMENT '结束时间',
    slot_minutes      INT         NOT NULL COMMENT '每段时长（分钟）',
    capacity_per_slot INT         NOT NULL COMMENT '每时段接单上限',
    created_at        DATETIME(3) NOT NULL,
    updated_at        DATETIME(3) NOT NULL,
    created_by        BIGINT      NULL,
    updated_by        BIGINT      NULL,
    PRIMARY KEY (id),
    KEY idx_merchant_location (merchant_id, location_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '自提时段规则';

CREATE TABLE store_pickup_blackout (
    id            BIGINT       NOT NULL COMMENT '雪花 ID',
    merchant_id   BIGINT       NOT NULL COMMENT '商户',
    location_id   BIGINT       NOT NULL COMMENT '门店 ID（store_location.id）',
    blackout_date DATE         NOT NULL COMMENT '不可预约日期',
    reason        VARCHAR(128) NULL COMMENT '原因（如店休、设备维护）',
    created_at    DATETIME(3)  NOT NULL,
    updated_at    DATETIME(3)  NOT NULL,
    created_by    BIGINT       NULL,
    updated_by    BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_location_date (merchant_id, location_id, blackout_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '自提不可预约日期';

CREATE TABLE store_pickup_slot_booking (
    id          BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id BIGINT      NOT NULL COMMENT '商户',
    location_id BIGINT      NOT NULL COMMENT '门店 ID（store_location.id）',
    slot_date   DATE        NOT NULL COMMENT '时段日期',
    slot_start  TIME        NOT NULL COMMENT '时段开始时间',
    capacity    INT         NOT NULL COMMENT '生成时从规则快照的容量',
    booked      INT         NOT NULL DEFAULT 0 COMMENT '已预约数',
    created_at  DATETIME(3) NOT NULL,
    updated_at  DATETIME(3) NOT NULL,
    created_by  BIGINT      NULL,
    updated_by  BIGINT      NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_location_slot (merchant_id, location_id, slot_date, slot_start)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '自提时段占用计数';

CREATE TABLE store_pickup_slot_reservation (
    id          BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id BIGINT      NOT NULL COMMENT '商户',
    location_id BIGINT      NOT NULL COMMENT '门店 ID（store_location.id）',
    slot_date   DATE        NOT NULL COMMENT '时段日期',
    slot_start  TIME        NOT NULL COMMENT '时段开始时间',
    biz_no      VARCHAR(64) NOT NULL COMMENT '业务单号（店铺订单号），幂等键',
    status      VARCHAR(16) NOT NULL COMMENT 'RESERVED / RELEASED',
    created_at  DATETIME(3) NOT NULL,
    updated_at  DATETIME(3) NOT NULL,
    created_by  BIGINT      NULL,
    updated_by  BIGINT      NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_biz_no (merchant_id, biz_no),
    KEY idx_merchant_location_slot (merchant_id, location_id, slot_date, slot_start)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '自提时段预约记录';
