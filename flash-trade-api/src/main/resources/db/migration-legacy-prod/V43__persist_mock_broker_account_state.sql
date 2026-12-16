CREATE TABLE mock_broker_account_states (
    broker_name VARCHAR(50) NOT NULL,
    account_id VARCHAR(100) NOT NULL,
    state_json LONGTEXT NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (broker_name, account_id)
);
