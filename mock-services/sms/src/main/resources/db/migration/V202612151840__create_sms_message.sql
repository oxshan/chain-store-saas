-- 模拟短信通道收到的短信。只用于开发和测试时查看，内容是明文。
CREATE TABLE sms_message (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    message_id    CHAR(32)     NOT NULL COMMENT '返回给调用方的消息 ID',
    phone         VARCHAR(20)  NOT NULL COMMENT '手机号',
    template_code VARCHAR(64)  NOT NULL COMMENT '模板码',
    params        JSON         NOT NULL COMMENT '模板参数',
    content       VARCHAR(500) NOT NULL COMMENT '渲染后的短信内容',
    created_at    DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_message_id (message_id),
    KEY idx_phone_id (phone, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '模拟短信';
