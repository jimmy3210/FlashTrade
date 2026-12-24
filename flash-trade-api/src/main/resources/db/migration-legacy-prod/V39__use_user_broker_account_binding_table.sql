CREATE TABLE t_user_broker_account_binding (
    user_id BIGINT NOT NULL,
    broker_account_id BIGINT NOT NULL,
    PRIMARY KEY (user_id),
    UNIQUE KEY uq_user_broker_account_binding_account (broker_account_id),
    CONSTRAINT fk_user_broker_account_binding_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_user_broker_account_binding_account
        FOREIGN KEY (broker_account_id) REFERENCES t_broker_account (id) ON DELETE CASCADE
) ENGINE = InnoDB;

INSERT INTO t_user_broker_account_binding (user_id, broker_account_id)
SELECT id, current_broker_account_id
FROM users
WHERE current_broker_account_id IS NOT NULL;

ALTER TABLE users
    DROP FOREIGN KEY fk_users_current_broker_account,
    DROP INDEX uq_users_current_broker_account,
    DROP COLUMN current_broker_account_id;
