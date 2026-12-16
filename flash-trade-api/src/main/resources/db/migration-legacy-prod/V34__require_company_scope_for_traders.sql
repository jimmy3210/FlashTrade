-- Company ownership is mandatory for every trader; do not infer missing ownership.
SET @unassigned_user_count = (
    SELECT COUNT(*)
    FROM users
    WHERE company_id IS NULL
);
SET @sql = IF(@unassigned_user_count > 0,
    'SIGNAL SQLSTATE ''45000'' SET MESSAGE_TEXT = ''V34 requires every trader to belong to a company; resolve unassigned users before migrating''',
    'SELECT 1');
PREPARE migration_guard FROM @sql;
EXECUTE migration_guard;
DEALLOCATE PREPARE migration_guard;

SET @duplicate_current_account_binding_count = (
    SELECT COUNT(*)
    FROM (
        SELECT current_broker_account_id
        FROM users
        WHERE current_broker_account_id IS NOT NULL
        GROUP BY current_broker_account_id
        HAVING COUNT(*) > 1
    ) duplicate_bindings
);
SET @sql = IF(@duplicate_current_account_binding_count > 0,
    'SIGNAL SQLSTATE ''45000'' SET MESSAGE_TEXT = ''V34 requires each current broker account to be bound to at most one user''',
    'SELECT 1');
PREPARE migration_guard FROM @sql;
EXECUTE migration_guard;
DEALLOCATE PREPARE migration_guard;

ALTER TABLE users
    DROP FOREIGN KEY fk_users_company,
    MODIFY COLUMN company_id BIGINT NOT NULL,
    ADD CONSTRAINT fk_users_company_required
        FOREIGN KEY (company_id) REFERENCES t_company (id),
    ADD UNIQUE KEY uq_users_current_broker_account (current_broker_account_id);
