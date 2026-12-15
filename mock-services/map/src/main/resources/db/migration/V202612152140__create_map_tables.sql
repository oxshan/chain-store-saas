-- 地图模拟服务（仿高德 Web 服务 API）：区划中心点、测试 POI、调用记录。只用于开发和测试。

CREATE TABLE region_center (
    adcode        VARCHAR(6)    NOT NULL COMMENT '区划编码（6 位），与后端 sys_region.code 一致',
    parent_adcode VARCHAR(6)    NOT NULL COMMENT '上级编码；省级为 0',
    name          VARCHAR(64)   NOT NULL COMMENT '名称（与 sys_region 一致；直辖市的市级为"市辖区"）',
    level         TINYINT       NOT NULL COMMENT '1 省 / 2 市 / 3 区县',
    pinyin        VARCHAR(64)   NOT NULL DEFAULT '' COMMENT '简称全拼（如 shanghai），用于 city 参数；没有时为空',
    lng           DECIMAL(10,6) NOT NULL COMMENT '中心点经度（GCJ-02）',
    lat           DECIMAL(10,6) NOT NULL COMMENT '中心点纬度（GCJ-02）',
    approximate   TINYINT(1)    NOT NULL COMMENT '1 = 数据集里没有该区划坐标，用的是上级中心点；逆地理编码不落到这类区划',
    PRIMARY KEY (adcode),
    KEY idx_parent (parent_adcode)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '省市区中心点';

CREATE TABLE test_poi (
    id         BIGINT        NOT NULL AUTO_INCREMENT,
    name       VARCHAR(64)   NOT NULL COMMENT 'POI 名称',
    type       VARCHAR(128)  NOT NULL COMMENT 'POI 类型（高德分类名称，如 购物服务;商场;购物中心）',
    typecode   VARCHAR(16)   NOT NULL COMMENT 'POI 分类码（如 060101）',
    adcode     VARCHAR(6)    NOT NULL COMMENT '所在区县编码',
    address    VARCHAR(255)  NOT NULL COMMENT '详细地址（不含省市区，如 南京西路1618号）',
    lng        DECIMAL(10,6) NOT NULL COMMENT '经度（GCJ-02）',
    lat        DECIMAL(10,6) NOT NULL COMMENT '纬度（GCJ-02）',
    tel        VARCHAR(32)   NULL,
    created_at DATETIME(3)   NOT NULL,
    updated_at DATETIME(3)   NOT NULL,
    PRIMARY KEY (id),
    KEY idx_adcode (adcode)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '测试 POI（网页上可增删改）';

CREATE TABLE call_log (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    api           VARCHAR(32)   NOT NULL COMMENT '接口：geo / regeo / ip / inputtips',
    request_query VARCHAR(2000) NOT NULL COMMENT '请求参数（key、sig 已打码）',
    client_ip     VARCHAR(64)   NULL,
    status        VARCHAR(1)    NULL COMMENT '响应的 status：1 成功 / 0 失败',
    infocode      VARCHAR(8)    NULL,
    response_body MEDIUMTEXT    NULL COMMENT '响应原文',
    duration_ms   INT           NOT NULL COMMENT '处理耗时（毫秒）',
    created_at    DATETIME(3)   NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '调用记录';
