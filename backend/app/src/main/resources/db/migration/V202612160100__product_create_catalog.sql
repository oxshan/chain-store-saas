-- 商品：分类、商品（总部商品 + 门店副本）、SKU、加购选项（data-model M3，商户业务表）。
-- 下发 / 同步相关的 prd_product_relation、prd_sync_policy、prd_sync_task 随复制模式另行迁移。

CREATE TABLE prd_category (
    id          BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id BIGINT      NOT NULL COMMENT '商户 ID',
    parent_id   BIGINT      NOT NULL DEFAULT 0 COMMENT '上级分类，0 = 一级（最多两级）',
    name        VARCHAR(32) NOT NULL COMMENT '名称',
    sort        INT         NOT NULL DEFAULT 0 COMMENT '排序值，小的在前',
    created_at  DATETIME(3) NOT NULL,
    updated_at  DATETIME(3) NOT NULL,
    created_by  BIGINT      NULL,
    updated_by  BIGINT      NULL,
    deleted     TINYINT(1)  NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_merchant_parent (merchant_id, parent_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '商品分类（总部与门店共用）';

CREATE TABLE prd_product (
    id                   BIGINT       NOT NULL COMMENT '雪花 ID',
    merchant_id          BIGINT       NOT NULL COMMENT '商户 ID',
    owner_type           VARCHAR(32)  NOT NULL COMMENT 'HQ 总部商品 / BRANCH 门店副本',
    location_id          BIGINT       NOT NULL DEFAULT 0 COMMENT 'HQ 为 0；BRANCH 为所属分店',
    source_product_id    BIGINT       NOT NULL DEFAULT 0 COMMENT 'BRANCH 指向总部商品；HQ 为 0',
    category_id          BIGINT       NOT NULL COMMENT '分类',
    title                VARCHAR(128) NOT NULL COMMENT '标题',
    subtitle             VARCHAR(255) NOT NULL DEFAULT '' COMMENT '副标题',
    main_image_key       VARCHAR(255) NOT NULL DEFAULT '' COMMENT '主图 key（public 桶）',
    image_keys           JSON         NOT NULL COMMENT '轮播图 key 列表',
    detail_html          MEDIUMTEXT   NOT NULL COMMENT '详情富文本（保存前已做白名单清洗）',
    fulfillment_type     VARCHAR(32)  NOT NULL COMMENT 'EXPRESS_ONLY / PICKUP_ONLY / BOTH',
    presale_lead_minutes INT          NOT NULL DEFAULT 0 COMMENT '提前预订时长（分钟），0 = 现货',
    seven_day_return     TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '七天无理由',
    freight_template_id  BIGINT       NULL COMMENT '运费模板；快递商品必填',
    status               VARCHAR(32)  NOT NULL COMMENT 'ON_SALE / OFF_SHELF',
    sort                 INT          NOT NULL DEFAULT 0 COMMENT '排序值，小的在前',
    content_version      INT          NOT NULL DEFAULT 1 COMMENT 'HQ：每次内容变更 +1，同步比对用',
    created_at           DATETIME(3)  NOT NULL,
    updated_at           DATETIME(3)  NOT NULL,
    created_by           BIGINT       NULL,
    updated_by           BIGINT       NULL,
    deleted              TINYINT(1)   NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_merchant_owner (merchant_id, owner_type, location_id, status, category_id),
    KEY idx_merchant_freight (merchant_id, freight_template_id),
    -- 同一分店对同一总部商品只有一个副本（只约束 BRANCH 行：HQ 行的表达式为 NULL，不参与唯一性）
    UNIQUE KEY uk_merchant_location_source (merchant_id, location_id, (IF(owner_type = 'BRANCH', source_product_id, NULL)))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '商品（总部商品 + 门店副本）';

CREATE TABLE prd_sku (
    id             BIGINT       NOT NULL COMMENT '雪花 ID',
    merchant_id    BIGINT       NOT NULL COMMENT '商户 ID',
    product_id     BIGINT       NOT NULL COMMENT '商品',
    owner_type     VARCHAR(32)  NOT NULL COMMENT 'HQ / BRANCH，同 prd_product',
    location_id    BIGINT       NOT NULL DEFAULT 0 COMMENT 'HQ 为 0；BRANCH 为所属分店',
    source_sku_id  BIGINT       NOT NULL DEFAULT 0 COMMENT 'BRANCH 指向总部 SKU；HQ 为 0',
    spec_json      JSON         NOT NULL COMMENT '规格，如 {"尺寸":"6寸","口味":"海盐橘子"}；单规格为 {}',
    spec_text      VARCHAR(255) NOT NULL DEFAULT '' COMMENT '展示用，如「6寸 / 海盐橘子」',
    sku_code       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT 'SKU 编码',
    original_price BIGINT       NOT NULL DEFAULT 0 COMMENT '划线价，单位分；0 = 无',
    price          BIGINT       NOT NULL COMMENT '售价，单位分；门店副本即门店售价',
    weight_grams   INT          NOT NULL DEFAULT 0 COMMENT '单件重量（克）',
    status         VARCHAR(32)  NOT NULL COMMENT 'ACTIVE / DISABLED',
    created_at     DATETIME(3)  NOT NULL,
    updated_at     DATETIME(3)  NOT NULL,
    created_by     BIGINT       NULL,
    updated_by     BIGINT       NULL,
    deleted        TINYINT(1)   NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_merchant_product (merchant_id, product_id),
    UNIQUE KEY uk_merchant_location_source (merchant_id, location_id, (IF(owner_type = 'BRANCH', source_sku_id, NULL)))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'SKU（总部 SKU + 门店副本 SKU）';

CREATE TABLE prd_option (
    id               BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id      BIGINT      NOT NULL COMMENT '商户 ID',
    product_id       BIGINT      NOT NULL COMMENT '商品（总部商品或副本）',
    name             VARCHAR(32) NOT NULL COMMENT '名称，如「蜡烛」「生日牌文字」',
    type             VARCHAR(32) NOT NULL COMMENT 'SELECT / TEXT',
    required         TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '是否必填',
    choices          JSON        NOT NULL COMMENT 'SELECT 的可选值；TEXT 为 []',
    source_option_id BIGINT      NOT NULL DEFAULT 0 COMMENT '副本指向总部加购项；总部为 0',
    created_at       DATETIME(3) NOT NULL,
    updated_at       DATETIME(3) NOT NULL,
    created_by       BIGINT      NULL,
    updated_by       BIGINT      NULL,
    deleted          TINYINT(1)  NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_merchant_product (merchant_id, product_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '加购选项';
