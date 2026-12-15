-- 短信发送日志（data-model「M7b 短信」，平台级表，在多租户插件忽略清单内）。流水类表：不更新、不删除。
-- content_masked 里验证码等敏感参数已替换为 ******，不落明文。频控计数与验证码放 Redis。
CREATE TABLE sys_sms_log (
    id             BIGINT       NOT NULL COMMENT '雪花 ID',
    phone          VARCHAR(20)  NOT NULL COMMENT '手机号',
    scene          VARCHAR(32)  NOT NULL COMMENT 'LOGIN / …',
    content_masked VARCHAR(255) NOT NULL COMMENT '短信内容（敏感参数已脱敏）',
    provider       VARCHAR(32)  NOT NULL COMMENT 'MOCK',
    status         VARCHAR(32)  NOT NULL COMMENT 'SENT / FAILED',
    created_at     DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_phone_created_at (phone, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '短信发送日志';
