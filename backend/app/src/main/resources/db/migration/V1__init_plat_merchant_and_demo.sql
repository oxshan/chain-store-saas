-- 地基：商户表 + 示例表。约定见 docs/architecture/data-model.md 第 0 节。

-- 商户（平台级表，在多租户插件忽略清单 plat_* 内）
CREATE TABLE plat_merchant (
    id                    BIGINT       NOT NULL COMMENT '雪花 ID',
    shop_code             VARCHAR(32)  NOT NULL COMMENT '店铺入口 /s/{shop_code}',
    name                  VARCHAR(64)  NOT NULL COMMENT '商户名称',
    logo_key              VARCHAR(255) NULL COMMENT 'Logo 对象 key',
    business_mode         VARCHAR(32)  NOT NULL COMMENT 'SINGLE / CHAIN',
    inventory_mode        VARCHAR(32)  NOT NULL COMMENT 'SHARED / PER_STORE；单店固定 PER_STORE；开店初始化后不可改',
    inventory_mode_locked TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '初始化完成后置 1',
    express_enabled       TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否开启快递',
    pickup_enabled        TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否开启自提',
    plan_id               BIGINT       NULL COMMENT '套餐',
    plan_expire_at        DATETIME(3)  NULL COMMENT '套餐到期时间',
    status                VARCHAR(32)  NOT NULL COMMENT 'ACTIVE / SUSPENDED',
    wx_sub_mchid          VARCHAR(32)  NULL COMMENT '微信子商户号（第一期由模拟服务分配）',
    application_id        BIGINT       NULL COMMENT '入驻申请',
    created_at            DATETIME(3)  NOT NULL,
    updated_at            DATETIME(3)  NOT NULL,
    created_by            BIGINT       NULL,
    updated_by            BIGINT       NULL,
    deleted               TINYINT(1)   NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_shop_code (shop_code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '商户';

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
