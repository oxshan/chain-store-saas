-- M1 账号（data-model「M1」）的最小子集：F1 审核通过时创建老板账号用；其余表由 F2 新增。

-- 平台级表（多租户忽略清单内）：一个手机号一个账号，可属于多个商户
CREATE TABLE auth_staff_account (
    id            BIGINT       NOT NULL COMMENT '雪花 ID',
    phone         VARCHAR(20)  NOT NULL COMMENT '手机号',
    password_hash VARCHAR(100) NULL COMMENT 'bcrypt；NULL = 尚未设置密码',
    name          VARCHAR(64)  NOT NULL COMMENT '姓名',
    status        VARCHAR(32)  NOT NULL COMMENT 'ACTIVE / DISABLED',
    created_at   DATETIME(3)  NOT NULL,
    updated_at   DATETIME(3)  NOT NULL,
    created_by   BIGINT       NULL,
    updated_by   BIGINT       NULL,
    deleted      TINYINT(1)   NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_phone (phone)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '员工账号';

CREATE TABLE auth_merchant_staff (
    id            BIGINT      NOT NULL COMMENT '雪花 ID',
    merchant_id   BIGINT      NOT NULL COMMENT '商户',
    account_id    BIGINT      NOT NULL COMMENT 'auth_staff_account.id',
    role          VARCHAR(32) NOT NULL COMMENT 'OWNER / ADMIN / STORE_MANAGER / CLERK',
    all_locations TINYINT(1)  NOT NULL DEFAULT 0 COMMENT 'OWNER / ADMIN 为 1',
    status        VARCHAR(32) NOT NULL COMMENT 'ACTIVE / DISABLED',
    created_at   DATETIME(3)  NOT NULL,
    updated_at   DATETIME(3)  NOT NULL,
    created_by   BIGINT       NULL,
    updated_by   BIGINT       NULL,
    deleted      TINYINT(1)   NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_account (merchant_id, account_id),
    KEY idx_account (account_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '商户员工';
