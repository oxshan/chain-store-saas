-- 微信支付模拟服务的数据。金额单位都是分。时间含义是 Asia/Shanghai。

CREATE TABLE sub_merchant (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    sub_mchid  VARCHAR(32) NOT NULL COMMENT '子商户号（特约商户号）',
    name       VARCHAR(64) NOT NULL COMMENT '商户名，收银台上显示',
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_sub_mchid (sub_mchid)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '模拟的子商户';

CREATE TABLE pay_order (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    sp_mchid       VARCHAR(32)  NOT NULL COMMENT '服务商商户号',
    sp_appid       VARCHAR(32)  NOT NULL,
    sub_mchid      VARCHAR(32)  NOT NULL,
    sub_appid      VARCHAR(32)  NULL,
    out_trade_no   VARCHAR(32)  NOT NULL COMMENT '商户订单号',
    transaction_id VARCHAR(32)  NULL COMMENT '微信支付订单号，支付成功后才有',
    prepay_id      VARCHAR(64)  NOT NULL COMMENT '预支付交易会话标识',
    trade_type     VARCHAR(16)  NOT NULL COMMENT 'MWEB（H5）/ JSAPI',
    trade_state    VARCHAR(32)  NOT NULL COMMENT 'NOTPAY / SUCCESS / REFUND / CLOSED',
    description    VARCHAR(127) NOT NULL,
    attach         VARCHAR(128) NULL,
    total          BIGINT       NOT NULL COMMENT '订单金额',
    refunded       BIGINT       NOT NULL DEFAULT 0 COMMENT '已受理的退款金额合计',
    notify_url     VARCHAR(255) NOT NULL,
    payer_openid   VARCHAR(128) NULL,
    time_expire    DATETIME(3)  NULL COMMENT '支付结束时间',
    success_time   DATETIME(3)  NULL,
    created_at     DATETIME(3)  NOT NULL,
    updated_at     DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_out_trade_no (sp_mchid, out_trade_no),
    UNIQUE KEY uk_prepay_id (prepay_id),
    UNIQUE KEY uk_transaction_id (transaction_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '模拟的支付订单';

CREATE TABLE pay_refund (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    refund_id      VARCHAR(32)  NOT NULL COMMENT '微信支付退款单号',
    sp_mchid       VARCHAR(32)  NOT NULL,
    sub_mchid      VARCHAR(32)  NOT NULL,
    out_refund_no  VARCHAR(64)  NOT NULL COMMENT '商户退款单号',
    out_trade_no   VARCHAR(32)  NOT NULL,
    transaction_id VARCHAR(32)  NOT NULL,
    reason         VARCHAR(80)  NULL,
    notify_url     VARCHAR(256) NULL,
    refund         BIGINT       NOT NULL COMMENT '退款金额',
    total          BIGINT       NOT NULL COMMENT '原订单金额',
    status         VARCHAR(32)  NOT NULL COMMENT 'PROCESSING / SUCCESS',
    success_time   DATETIME(3)  NULL,
    created_at     DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_refund_id (refund_id),
    UNIQUE KEY uk_out_refund_no (sp_mchid, out_refund_no),
    KEY idx_status (status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '模拟的退款单';

CREATE TABLE notification (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    notify_id       CHAR(36)     NOT NULL COMMENT '通知 ID，重发时不变',
    event_type      VARCHAR(32)  NOT NULL COMMENT 'TRANSACTION.SUCCESS / REFUND.SUCCESS',
    biz_no          VARCHAR(64)  NOT NULL COMMENT '商户订单号或商户退款单号',
    sub_mchid       VARCHAR(32)  NOT NULL,
    notify_url      VARCHAR(256) NOT NULL,
    body            TEXT         NOT NULL COMMENT '通知报文（resource 已加密），重发时不变',
    plain_resource  TEXT         NOT NULL COMMENT '加密前的 resource，只为了在网页上查看',
    status          VARCHAR(16)  NOT NULL COMMENT 'PENDING 待推送或等待重试 / SUCCESS 对方已应答成功 / FAILED 重试次数用完',
    auto_attempts   INT          NOT NULL DEFAULT 0 COMMENT '自动推送次数（不含手动重发）',
    next_attempt_at DATETIME(3)  NULL COMMENT '下次自动推送时间',
    created_at      DATETIME(3)  NOT NULL,
    updated_at      DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_notify_id (notify_id),
    KEY idx_due (status, next_attempt_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '回调通知';

CREATE TABLE notify_attempt (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    notification_id BIGINT        NOT NULL,
    manual          TINYINT(1)    NOT NULL COMMENT '1 = 网页上手动重发',
    request_headers TEXT          NOT NULL,
    response_status INT           NULL COMMENT '对方的 HTTP 状态码；没连上或超时为空',
    response_body   VARCHAR(1000) NULL,
    error           VARCHAR(500)  NULL COMMENT '没连上、超时等',
    success         TINYINT(1)    NOT NULL,
    duration_ms     INT           NOT NULL,
    created_at      DATETIME(3)   NOT NULL,
    PRIMARY KEY (id),
    KEY idx_notification (notification_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '每一次回调推送的请求和应答';
