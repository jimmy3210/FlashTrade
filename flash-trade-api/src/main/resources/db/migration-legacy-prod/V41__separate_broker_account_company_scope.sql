SET @invalid_account_company_count = (
    SELECT COUNT(*)
    FROM t_broker_account a
    LEFT JOIN users u ON u.id = a.user_id
    LEFT JOIN t_company c ON c.id = u.company_id
    WHERE u.id IS NULL OR u.company_id IS NULL OR c.id IS NULL
);
SET @sql = IF(@invalid_account_company_count > 0,
    'SIGNAL SQLSTATE ''45000'' SET MESSAGE_TEXT = ''V41 requires every broker account to map to a valid company through its current owner; resolve account ownership before migrating''',
    'SELECT 1');
PREPARE migration_guard FROM @sql;
EXECUTE migration_guard;
DEALLOCATE PREPARE migration_guard;

SET @cross_company_binding_count = (
    SELECT COUNT(*)
    FROM t_user_broker_account_binding binding
    JOIN t_broker_account a ON a.id = binding.broker_account_id
    JOIN users u_owner ON u_owner.id = a.user_id
    LEFT JOIN users u_bound ON u_bound.id = binding.user_id
    WHERE u_bound.id IS NULL
       OR u_bound.company_id IS NULL
       OR u_owner.company_id <> u_bound.company_id
);
SET @sql = IF(@cross_company_binding_count > 0,
    'SIGNAL SQLSTATE ''45000'' SET MESSAGE_TEXT = ''V41 refuses to migrate broker account bindings across companies; resolve each binding explicitly before migrating''',
    'SELECT 1');
PREPARE migration_guard FROM @sql;
EXECUTE migration_guard;
DEALLOCATE PREPARE migration_guard;

ALTER TABLE t_broker_account
    ADD COLUMN company_id BIGINT NULL AFTER id;

UPDATE t_broker_account a
JOIN users u ON u.id = a.user_id
SET a.company_id = u.company_id;

SET @unmapped_account_company_count = (
    SELECT COUNT(*)
    FROM t_broker_account
    WHERE company_id IS NULL
);
SET @sql = IF(@unmapped_account_company_count > 0,
    'SIGNAL SQLSTATE ''45000'' SET MESSAGE_TEXT = ''V41 account company backfill was incomplete; no account owner was inferred''',
    'SELECT 1');
PREPARE migration_guard FROM @sql;
EXECUTE migration_guard;
DEALLOCATE PREPARE migration_guard;

ALTER TABLE t_broker_account
    MODIFY COLUMN company_id BIGINT NOT NULL,
    ADD INDEX idx_broker_account_company (company_id),
    ADD CONSTRAINT fk_broker_account_company
        FOREIGN KEY (company_id) REFERENCES t_company (id),
    DROP FOREIGN KEY fk_broker_account_user,
    DROP INDEX uq_broker_account_user_id,
    DROP COLUMN user_id;
