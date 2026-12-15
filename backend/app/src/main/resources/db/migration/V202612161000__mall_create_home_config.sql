CREATE TABLE mall_home_config (
    id               BIGINT       NOT NULL COMMENT '雪花主键',
    merchant_id      BIGINT       NOT NULL COMMENT '商户 ID',
    banners          JSON         NOT NULL COMMENT '轮播图列表',
    category_entries JSON         NOT NULL COMMENT '首页分类入口列表',
    notice           VARCHAR(255) NULL     COMMENT '店铺公告',
    product_groups   JSON         NOT NULL COMMENT '首页商品分组列表',
    published_at     DATETIME(3)  NULL     COMMENT '最近发布时间',
    created_at       DATETIME(3)  NOT NULL,
    updated_at       DATETIME(3)  NOT NULL,
    created_by       BIGINT       NULL,
    updated_by       BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_mall_home_config_merchant (merchant_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'M10 店铺首页装修配置（每商户一套）';
