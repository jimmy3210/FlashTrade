ALTER TABLE orders
    ADD COLUMN order_source VARCHAR(20) NOT NULL DEFAULT 'FLASH_TRADE'
        COMMENT 'FLASH_TRADE or BROKER' AFTER broker_name,
    ADD UNIQUE KEY uk_orders_broker_account_external (
        broker_name, account_id, external_order_id
    );

CREATE TABLE broker_sync_state (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    broker_account_id   BIGINT       NOT NULL,
    data_type           VARCHAR(16)  NOT NULL COMMENT 'ORDERS or POSITIONS',
    status              VARCHAR(16)  NOT NULL COMMENT 'RUNNING, SUCCESS, or FAILED',
    last_attempt_at     DATETIME(6)  NULL,
    last_success_at     DATETIME(6)  NULL,
    last_error_code     VARCHAR(64)  NULL,
    updated_at          DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
                                     ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_broker_sync_state_account_type (broker_account_id, data_type),
    CONSTRAINT fk_broker_sync_state_account
        FOREIGN KEY (broker_account_id) REFERENCES t_broker_account (id)
        ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '券商账户订单和持仓快照同步状态';
