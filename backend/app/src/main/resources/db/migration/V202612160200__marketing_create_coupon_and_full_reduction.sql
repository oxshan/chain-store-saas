-- 优惠券模板、适用范围、用户券、满减活动（data-model M9，商户业务表）。
CREATE TABLE mkt_coupon_template (
    id                  BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id         BIGINT      NOT NULL COMMENT '商户 ID',
    name                VARCHAR(64) NOT NULL COMMENT '优惠券名称',
    type                VARCHAR(32) NOT NULL COMMENT 'AMOUNT_OFF（满减券）/ DISCOUNT（折扣券）',
    threshold_amount    BIGINT      NOT NULL DEFAULT 0 COMMENT '使用门槛，单位分，0 = 无门槛',
    discount_amount     BIGINT      NULL COMMENT '满减券面额，单位分',
    discount_rate       INT         NULL COMMENT '折扣券折扣率，1-99（85 = 8.5 折）',
    max_discount_amount BIGINT      NULL COMMENT '折扣券封顶金额，单位分',
    store_scope         VARCHAR(32) NOT NULL COMMENT 'ALL / SPECIFIED',
    product_scope       VARCHAR(32) NOT NULL COMMENT 'ALL / SPECIFIED',
    valid_type          VARCHAR(32) NOT NULL COMMENT 'FIXED（起止时间）/ RELATIVE（领取后 N 天）',
    valid_start         DATETIME(3) NULL COMMENT '固定有效期开始',
    valid_end           DATETIME(3) NULL COMMENT '固定有效期结束',
    valid_days          INT         NULL COMMENT '相对有效期天数',
    total_qty           INT         NOT NULL COMMENT '发放总量',
    issued_qty          INT         NOT NULL DEFAULT 0 COMMENT '已发放数量',
    per_customer_limit  INT         NOT NULL COMMENT '每人限领数量',
    status              VARCHAR(32) NOT NULL COMMENT 'ACTIVE / STOPPED',
    created_at          DATETIME(3) NOT NULL,
    updated_at          DATETIME(3) NOT NULL,
    created_by          BIGINT      NULL,
    updated_by          BIGINT      NULL,
    PRIMARY KEY (id),
    KEY idx_merchant_status (merchant_id, status),
    CONSTRAINT chk_mkt_coupon_issued_le_total CHECK (issued_qty >= 0 AND issued_qty <= total_qty)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '优惠券模板（M9）';

CREATE TABLE mkt_coupon_scope_relation (
    id          BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id BIGINT      NOT NULL COMMENT '商户 ID',
    template_id BIGINT      NOT NULL COMMENT '券模板 ID',
    scope_type  VARCHAR(32) NOT NULL COMMENT 'STORE / PRODUCT',
    target_id   BIGINT      NOT NULL COMMENT '门店 ID 或总部商品 ID',
    created_at  DATETIME(3) NOT NULL,
    updated_at  DATETIME(3) NOT NULL,
    created_by  BIGINT      NULL,
    updated_by  BIGINT      NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_template_scope_target (merchant_id, template_id, scope_type, target_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '优惠券适用范围关联（M9）';

CREATE TABLE mkt_member_coupon (
    id            BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id   BIGINT      NOT NULL COMMENT '商户 ID',
    template_id   BIGINT      NOT NULL COMMENT '券模板 ID',
    customer_id   BIGINT      NOT NULL COMMENT '顾客 ID',
    member_id     BIGINT      NOT NULL COMMENT '会员 ID',
    status        VARCHAR(32) NOT NULL COMMENT 'UNUSED / LOCKED / USED / EXPIRED',
    valid_start   DATETIME(3) NOT NULL COMMENT '有效期开始',
    valid_end     DATETIME(3) NOT NULL COMMENT '有效期结束',
    shop_order_id BIGINT      NULL COMMENT '使用/锁定该券的店铺级订单 ID',
    used_at       DATETIME(3) NULL COMMENT '核销时间',
    created_at    DATETIME(3) NOT NULL,
    updated_at    DATETIME(3) NOT NULL,
    created_by    BIGINT      NULL,
    updated_by    BIGINT      NULL,
    PRIMARY KEY (id),
    KEY idx_merchant_customer_status (merchant_id, customer_id, status),
    KEY idx_merchant_template_customer (merchant_id, template_id, customer_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '用户优惠券（M9）';

CREATE TABLE mkt_full_reduction (
    id            BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id   BIGINT      NOT NULL COMMENT '商户 ID',
    name          VARCHAR(64) NOT NULL COMMENT '活动名称',
    tiers         JSON        NOT NULL COMMENT '满减阶梯 [{"threshold":20000,"reduce":2000}]',
    store_scope   VARCHAR(32) NOT NULL COMMENT 'ALL / SPECIFIED',
    product_scope VARCHAR(32) NOT NULL COMMENT 'ALL / SPECIFIED',
    start_at      DATETIME(3) NOT NULL COMMENT '活动开始时间',
    end_at        DATETIME(3) NOT NULL COMMENT '活动结束时间',
    status        VARCHAR(32) NOT NULL COMMENT 'ACTIVE / STOPPED',
    created_at    DATETIME(3) NOT NULL,
    updated_at    DATETIME(3) NOT NULL,
    created_by    BIGINT      NULL,
    updated_by    BIGINT      NULL,
    PRIMARY KEY (id),
    KEY idx_merchant_status_time (merchant_id, status, start_at, end_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '满减活动（M9）';

CREATE TABLE mkt_full_reduction_scope_relation (
    id          BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id BIGINT      NOT NULL COMMENT '商户 ID',
    activity_id BIGINT      NOT NULL COMMENT '满减活动 ID',
    scope_type  VARCHAR(32) NOT NULL COMMENT 'STORE / PRODUCT',
    target_id   BIGINT      NOT NULL COMMENT '门店 ID 或总部商品 ID',
    created_at  DATETIME(3) NOT NULL,
    updated_at  DATETIME(3) NOT NULL,
    created_by  BIGINT      NULL,
    updated_by  BIGINT      NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_activity_scope_target (merchant_id, activity_id, scope_type, target_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '满减活动适用范围关联（M9）';
