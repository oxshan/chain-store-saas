-- 物流公司字典（data-model M6，平台级表，在多租户插件忽略清单内）。provider_code 为快递 100 公司编码。
CREATE TABLE ful_logistics_company (
    id            BIGINT      NOT NULL COMMENT 'ID',
    code          VARCHAR(32) NOT NULL COMMENT '本系统编码',
    name          VARCHAR(64) NOT NULL COMMENT '名称',
    provider_code VARCHAR(32) NOT NULL COMMENT '快递 100 公司编码',
    sort          INT         NOT NULL DEFAULT 0 COMMENT '排序，越小越靠前',
    enabled       TINYINT(1)  NOT NULL DEFAULT 1 COMMENT '是否启用',
    created_at    DATETIME(3) NOT NULL,
    updated_at    DATETIME(3) NOT NULL,
    created_by    BIGINT      NULL,
    updated_by    BIGINT      NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_code (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '物流公司';

INSERT INTO ful_logistics_company (id, code, name, provider_code, sort, enabled, created_at, updated_at) VALUES
    (1,  'SF',   '顺丰速运',     'shunfeng',       10,  1, NOW(3), NOW(3)),
    (2,  'JD',   '京东物流',     'jd',             20,  1, NOW(3), NOW(3)),
    (3,  'ZTO',  '中通快递',     'zhongtong',      30,  1, NOW(3), NOW(3)),
    (4,  'YTO',  '圆通速递',     'yuantong',       40,  1, NOW(3), NOW(3)),
    (5,  'YD',   '韵达快递',     'yunda',          50,  1, NOW(3), NOW(3)),
    (6,  'STO',  '申通快递',     'shentong',       60,  1, NOW(3), NOW(3)),
    (7,  'EMS',  'EMS',          'ems',            70,  1, NOW(3), NOW(3)),
    (8,  'YZPY', '邮政快递包裹', 'youzhengguonei', 80,  1, NOW(3), NOW(3)),
    (9,  'JTSD', '极兔速递',     'jtexpress',      90,  1, NOW(3), NOW(3)),
    (10, 'DBKD', '德邦快递',     'debangkuaidi',   100, 1, NOW(3), NOW(3));
