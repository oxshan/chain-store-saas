-- M0 平台 / 商户（data-model「M0」）。plat_* 都是平台级表，在多租户插件忽略清单内，没有 merchant_id 过滤。

CREATE TABLE plat_admin (
    id            BIGINT       NOT NULL COMMENT '雪花 ID',
    username      VARCHAR(64)  NOT NULL COMMENT '登录名',
    password_hash VARCHAR(100) NOT NULL COMMENT 'bcrypt',
    name          VARCHAR(64)  NOT NULL COMMENT '姓名',
    status        VARCHAR(32)  NOT NULL COMMENT 'ACTIVE / DISABLED',
    created_at   DATETIME(3)  NOT NULL,
    updated_at   DATETIME(3)  NOT NULL,
    created_by   BIGINT       NULL,
    updated_by   BIGINT       NULL,
    deleted      TINYINT(1)   NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_username (username)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '平台管理员';

CREATE TABLE plat_plan (
    id           BIGINT      NOT NULL COMMENT '雪花 ID',
    name         VARCHAR(64) NOT NULL COMMENT '套餐名称',
    max_stores   INT         NOT NULL COMMENT '门店 + 仓库总数上限',
    max_products INT         NOT NULL COMMENT '商品数上限',
    status       VARCHAR(32) NOT NULL COMMENT 'ACTIVE / DISABLED',
    created_at   DATETIME(3)  NOT NULL,
    updated_at   DATETIME(3)  NOT NULL,
    created_by   BIGINT       NULL,
    updated_by   BIGINT       NULL,
    deleted      TINYINT(1)   NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '套餐';

CREATE TABLE plat_merchant_application (
    id               BIGINT       NOT NULL COMMENT '雪花 ID',
    company_name     VARCHAR(128) NOT NULL COMMENT '主体名称',
    license_no       VARCHAR(64)  NOT NULL COMMENT '统一社会信用代码',
    license_file_key VARCHAR(255) NULL COMMENT '营业执照，Bitiful 私有桶 key',
    contact_name     VARCHAR(64)  NOT NULL COMMENT '联系人',
    contact_phone    VARCHAR(20)  NOT NULL COMMENT '联系人手机号',
    shop_name        VARCHAR(64)  NOT NULL COMMENT '拟开店铺名称',
    business_mode    VARCHAR(32)  NOT NULL COMMENT 'SINGLE / CHAIN',
    status           VARCHAR(32)  NOT NULL COMMENT 'PENDING / APPROVED / REJECTED',
    reject_reason    VARCHAR(255) NULL COMMENT '驳回原因',
    reviewed_by      BIGINT       NULL COMMENT '审核人（plat_admin.id）',
    reviewed_at      DATETIME(3)  NULL COMMENT '审核时间',
    merchant_id      BIGINT       NULL COMMENT '审核通过后回填',
    created_at   DATETIME(3)  NOT NULL,
    updated_at   DATETIME(3)  NOT NULL,
    created_by   BIGINT       NULL,
    updated_by   BIGINT       NULL,
    deleted      TINYINT(1)   NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_contact_phone (contact_phone),
    KEY idx_status_created (status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '入驻申请';

CREATE TABLE plat_merchant_setting (
    merchant_id              BIGINT      NOT NULL COMMENT '商户 ID（主键，1:1）',
    unpaid_cancel_minutes    INT         NOT NULL DEFAULT 15 COMMENT '未支付自动取消（分钟）',
    auto_confirm_days        INT         NOT NULL DEFAULT 7 COMMENT '发货后自动确认收货（天）',
    points_earn_per_yuan     INT         NOT NULL DEFAULT 1 COMMENT '每实付 1 元得多少积分',
    points_per_yuan          INT         NOT NULL DEFAULT 100 COMMENT '多少积分抵 1 元',
    points_max_deduct_ratio  INT         NOT NULL DEFAULT 50 COMMENT '积分最多抵实付的百分比',
    after_sale_days          INT         NOT NULL DEFAULT 7 COMMENT '确认收货 / 核销后可申请售后的天数',
    pickup_overdue_days      INT         NOT NULL DEFAULT 0 COMMENT '超过取货日期多少天后标记超期未取',
    signed_auto_confirm_days INT         NOT NULL DEFAULT 3 COMMENT '全部包裹签收后多少天自动确认收货',
    created_at               DATETIME(3) NOT NULL,
    updated_at               DATETIME(3) NOT NULL,
    created_by               BIGINT      NULL,
    updated_by               BIGINT      NULL,
    PRIMARY KEY (merchant_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '商户配置';

-- 商户列表按状态 / 套餐筛选，每日任务按到期时间扫描
ALTER TABLE plat_merchant
    ADD KEY idx_status_expire (status, plan_expire_at),
    ADD KEY idx_plan (plan_id);
