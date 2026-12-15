-- 会员与积分流水（data-model M8，商户业务表）。
CREATE TABLE mbr_member (
    id                BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id       BIGINT      NOT NULL COMMENT '商户 ID',
    customer_id       BIGINT      NOT NULL COMMENT '顾客 ID（auth_customer.id，平台级账号）',
    points_balance    INT         NOT NULL DEFAULT 0 COMMENT '积分余额',
    total_paid_amount BIGINT      NOT NULL DEFAULT 0 COMMENT '累计实付，单位分',
    order_count       INT         NOT NULL DEFAULT 0 COMMENT '累计支付订单数',
    joined_at         DATETIME(3) NOT NULL COMMENT '入会时间，只在首次写入',
    last_order_at     DATETIME(3) NULL COMMENT '最近一次支付时间',
    version           INT         NOT NULL DEFAULT 0 COMMENT '乐观锁',
    created_at        DATETIME(3) NOT NULL,
    updated_at        DATETIME(3) NOT NULL,
    created_by        BIGINT      NULL,
    updated_by        BIGINT      NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_customer (merchant_id, customer_id),
    KEY idx_merchant_joined (merchant_id, joined_at),
    CONSTRAINT chk_mbr_member_points_non_negative CHECK (points_balance >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '会员（按商户隔离，R6）';

CREATE TABLE mbr_points_ledger (
    id            BIGINT       NOT NULL COMMENT '雪花 ID',
    merchant_id   BIGINT       NOT NULL COMMENT '商户 ID',
    member_id     BIGINT       NOT NULL COMMENT '会员 ID',
    change_points INT          NOT NULL COMMENT '变动积分，增加为正、减少为负',
    balance_after INT          NOT NULL COMMENT '变动后余额，与会员余额一致',
    biz_type      VARCHAR(32)  NOT NULL COMMENT 'EARN / USE / USE_RETURN / EARN_REVOKE / ADJUST',
    biz_no        VARCHAR(64)  NOT NULL COMMENT '业务单号，同一业务类型下唯一（幂等）',
    remark        VARCHAR(255) NULL COMMENT '备注；ADJUST 必填',
    operator_id   BIGINT       NULL COMMENT '操作员工 ID；系统记账为 NULL',
    created_at    DATETIME(3)  NOT NULL,
    updated_at    DATETIME(3)  NOT NULL,
    created_by    BIGINT       NULL,
    updated_by    BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_biz (merchant_id, biz_type, biz_no),
    KEY idx_merchant_member_created (merchant_id, member_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '积分流水（不可删改）';
