ALTER TABLE t_broker_dev_account
    MODIFY COLUMN app_key TEXT NOT NULL COMMENT 'AES-GCM encrypted developer App Key',
    MODIFY COLUMN app_secret TEXT NOT NULL COMMENT 'AES-GCM encrypted developer App Secret',
    ADD COLUMN updated_at DATETIME NOT NULL
        DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP;

INSERT INTO t_broker (broker_code, broker_name, auth_type)
SELECT 'tastytrade', 'Tastytrade', 'OAUTH2'
WHERE NOT EXISTS (
    SELECT 1 FROM t_broker WHERE broker_code = 'tastytrade'
);
