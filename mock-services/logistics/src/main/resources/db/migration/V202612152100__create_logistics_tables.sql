-- 物流模拟服务（仿快递 100）：运单、轨迹、推送任务与推送记录。只用于开发和测试。

CREATE TABLE waybill (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    com             VARCHAR(32)   NOT NULL COMMENT '快递公司编码（快递 100 编码，小写）',
    num             VARCHAR(40)   NOT NULL COMMENT '运单号',
    state_code      VARCHAR(8)    NOT NULL COMMENT '当前状态：快递 100 的高级物流状态值（如 1、0、1001、5、301）',
    monitor_status  VARCHAR(16)   NOT NULL COMMENT '监控状态：polling 监控中 / shutdown 结束',
    auto_advance    TINYINT(1)    NOT NULL COMMENT '是否自动推进',
    next_advance_at DATETIME(3)   NULL COMMENT '下一次自动推进的时间',
    subscribed      TINYINT(1)    NOT NULL DEFAULT 0 COMMENT '是否已订阅',
    callback_url    VARCHAR(1024) NULL COMMENT '订阅时给的回调地址',
    salt            VARCHAR(128)  NULL COMMENT '订阅时给的签名随机串；为空时推送不带 sign',
    resultv2        VARCHAR(8)    NULL COMMENT '订阅时给的 resultv2',
    phone           VARCHAR(32)   NULL,
    subscribed_at   DATETIME(3)   NULL,
    created_at      DATETIME(3)   NOT NULL,
    updated_at      DATETIME(3)   NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_com_num (com, num),
    KEY idx_auto_next (auto_advance, next_advance_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '模拟运单';

CREATE TABLE waybill_trace (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    waybill_id BIGINT       NOT NULL,
    trace_time DATETIME     NOT NULL COMMENT '轨迹时间（秒）',
    state_code VARCHAR(8)   NOT NULL COMMENT '高级物流状态值',
    context    VARCHAR(500) NOT NULL COMMENT '轨迹内容',
    created_at DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_waybill (waybill_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '模拟轨迹';

CREATE TABLE push_task (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    waybill_id      BIGINT        NOT NULL,
    trigger_type    VARCHAR(16)   NOT NULL COMMENT 'SUBSCRIBE 订阅后首次 / AUTO 自动推进 / MANUAL 手动推进 / RESEND 手动重发',
    callback_url    VARCHAR(1024) NOT NULL,
    param           MEDIUMTEXT    NOT NULL COMMENT '推送的 param（JSON 原文，重试时不变）',
    sign            VARCHAR(64)   NULL COMMENT 'MD5(param + salt) 大写；订阅时没给 salt 则为空',
    status          VARCHAR(16)   NOT NULL COMMENT 'PENDING 待推送 / SENDING 推送中 / SUCCESS 成功 / ABANDONED 连续失败已放弃 / SUPERSEDED 被更新的推送取代',
    attempts        INT           NOT NULL DEFAULT 0 COMMENT '已推送次数',
    next_attempt_at DATETIME(3)   NOT NULL,
    created_at      DATETIME(3)   NOT NULL,
    updated_at      DATETIME(3)   NOT NULL,
    PRIMARY KEY (id),
    KEY idx_status_next (status, next_attempt_at),
    KEY idx_waybill (waybill_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '推送任务';

CREATE TABLE push_log (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    task_id       BIGINT        NOT NULL,
    waybill_id    BIGINT        NOT NULL,
    attempt       INT           NOT NULL COMMENT '第几次推送',
    success       TINYINT(1)    NOT NULL,
    http_status   INT           NULL,
    response_body VARCHAR(1000) NULL,
    error         VARCHAR(500)  NULL COMMENT '失败原因',
    created_at    DATETIME(3)   NOT NULL,
    PRIMARY KEY (id),
    KEY idx_waybill (waybill_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '推送记录（每次请求一条）';
