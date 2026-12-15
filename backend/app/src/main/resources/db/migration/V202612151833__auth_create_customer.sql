-- 顾客与收货地址（data-model「M1 账号与权限」）。都是平台级表（PRD R8：顾客账号跨商户通用），在多租户插件忽略清单内，没有 merchant_id。

CREATE TABLE auth_customer (
    id         BIGINT       NOT NULL COMMENT '雪花 ID',
    phone      VARCHAR(20)  NOT NULL COMMENT '手机号',
    nickname   VARCHAR(64)  NOT NULL COMMENT '昵称',
    avatar_key VARCHAR(255) NULL COMMENT '头像对象 key',
    status     VARCHAR(32)  NOT NULL COMMENT 'ACTIVE / DISABLED',
    created_at DATETIME(3)  NOT NULL,
    updated_at DATETIME(3)  NOT NULL,
    created_by BIGINT       NULL,
    updated_by BIGINT       NULL,
    deleted    TINYINT(1)   NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_phone (phone)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '顾客';

CREATE TABLE auth_customer_address (
    id             BIGINT       NOT NULL COMMENT '雪花 ID',
    customer_id    BIGINT       NOT NULL COMMENT '顾客 ID',
    receiver_name  VARCHAR(64)  NOT NULL COMMENT '收货人',
    receiver_phone VARCHAR(20)  NOT NULL COMMENT '收货手机号',
    province_code  VARCHAR(12)  NOT NULL COMMENT '省，关联 sys_region',
    city_code      VARCHAR(12)  NOT NULL COMMENT '市',
    district_code  VARCHAR(12)  NULL COMMENT '区县；不设区的市（东莞、中山、儋州）为空',
    detail         VARCHAR(255) NOT NULL COMMENT '详细地址',
    is_default     TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否默认地址；每个顾客最多一个',
    created_at     DATETIME(3)  NOT NULL,
    updated_at     DATETIME(3)  NOT NULL,
    created_by     BIGINT       NULL,
    updated_by     BIGINT       NULL,
    deleted        TINYINT(1)   NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_customer_id (customer_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '收货地址';
