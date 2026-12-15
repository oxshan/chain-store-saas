-- 行政区划（data-model「通用 sys_」，平台级表，在多租户插件忽略清单内）。字典数据，不带公共列。
CREATE TABLE sys_region (
    code        VARCHAR(12) NOT NULL COMMENT '区划编码（6 位）',
    parent_code VARCHAR(12) NOT NULL COMMENT '上级编码；省级为 0',
    name        VARCHAR(64) NOT NULL COMMENT '名称',
    level       TINYINT     NOT NULL COMMENT '1 省 / 2 市 / 3 区',
    PRIMARY KEY (code),
    KEY idx_parent_code (parent_code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '行政区划';
