CREATE TABLE ful_shipment_trace (
    id          BIGINT       NOT NULL,
    merchant_id BIGINT       NOT NULL,
    shipment_id BIGINT       NOT NULL,
    trace_time  DATETIME(3)  NOT NULL,
    context     VARCHAR(500) NOT NULL,
    state       VARCHAR(8)   NULL,
    area_name   VARCHAR(128) NULL,
    trace_hash  CHAR(32)     NOT NULL,
    created_at  DATETIME(3)  NOT NULL,
    updated_at  DATETIME(3)  NOT NULL,
    created_by  BIGINT       NULL,
    updated_by  BIGINT       NULL,
    PRIMARY KEY (id),
    KEY idx_ful_shipment_trace_shipment_time (merchant_id, shipment_id, trace_time),
    UNIQUE KEY uk_ful_shipment_trace_hash (merchant_id, shipment_id, trace_hash)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'M6 物流轨迹';

CREATE TABLE ful_track_notify_log (
    id              BIGINT      NOT NULL,
    provider        VARCHAR(32) NOT NULL,
    company_code    VARCHAR(32) NULL,
    waybill_no      VARCHAR(64) NULL,
    raw_body        TEXT        NULL,
    signature_valid TINYINT(1)  NOT NULL,
    process_result  VARCHAR(64) NOT NULL,
    created_at      DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_ful_track_notify_log_waybill (company_code, waybill_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'M6 物流推送日志';
