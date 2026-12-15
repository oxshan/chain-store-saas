-- 运费模板与规则（data-model M6，商户业务表）。
CREATE TABLE ful_freight_template (
    id                    BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id           BIGINT      NOT NULL COMMENT '商户 ID',
    name                  VARCHAR(64) NOT NULL COMMENT '模板名称',
    charge_type           VARCHAR(32) NOT NULL COMMENT 'BY_PIECE 按件 / BY_WEIGHT 按重量',
    free_threshold_amount BIGINT      NOT NULL DEFAULT 0 COMMENT '满额包邮门槛，单位分；0 = 不包邮',
    created_at            DATETIME(3) NOT NULL,
    updated_at            DATETIME(3) NOT NULL,
    created_by            BIGINT      NULL,
    updated_by            BIGINT      NULL,
    deleted               TINYINT(1)  NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_merchant_id (merchant_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '运费模板';

CREATE TABLE ful_freight_rule (
    id              BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id     BIGINT      NOT NULL COMMENT '商户 ID',
    template_id     BIGINT      NOT NULL COMMENT '运费模板 ID',
    region_codes    JSON        NOT NULL COMMENT '省级编码列表；默认规则为 []',
    is_default      TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '1 = 默认规则，适用其余地区',
    first_unit      INT         NOT NULL COMMENT '首件（件）或首重（克）',
    first_fee       BIGINT      NOT NULL COMMENT '首件 / 首重运费，单位分',
    additional_unit INT         NOT NULL COMMENT '续件（件）或续重（克）',
    additional_fee  BIGINT      NOT NULL COMMENT '续件 / 续重运费，单位分',
    deliverable     TINYINT(1)  NOT NULL DEFAULT 1 COMMENT '0 = 该地区不配送',
    created_at      DATETIME(3) NOT NULL,
    updated_at      DATETIME(3) NOT NULL,
    created_by      BIGINT      NULL,
    updated_by      BIGINT      NULL,
    deleted         TINYINT(1)  NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_merchant_template (merchant_id, template_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '运费规则';
