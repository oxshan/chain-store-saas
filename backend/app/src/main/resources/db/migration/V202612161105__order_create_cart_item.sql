CREATE TABLE ord_cart_item (
    id             BIGINT       NOT NULL,
    merchant_id    BIGINT       NOT NULL,
    customer_id    BIGINT       NOT NULL,
    hq_product_id  BIGINT       NOT NULL,
    hq_sku_id      BIGINT       NOT NULL,
    options_json   JSON         NOT NULL,
    options_hash   CHAR(32)     NOT NULL,
    qty            INT          NOT NULL,
    selected       TINYINT(1)   NOT NULL DEFAULT 1,
    created_at     DATETIME(3)  NOT NULL,
    updated_at     DATETIME(3)  NOT NULL,
    created_by     BIGINT       NULL,
    updated_by     BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cart_item (merchant_id, customer_id, hq_sku_id, options_hash),
    KEY idx_cart_customer (merchant_id, customer_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'M5 顾客跨店购物车';
