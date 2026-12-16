SET @duplicate_account_owner_count = (
    SELECT COUNT(*)
    FROM (
        SELECT user_id
        FROM t_broker_account
        GROUP BY user_id
        HAVING COUNT(*) > 1
    ) duplicate_account_owners
);
SET @sql = IF(@duplicate_account_owner_count > 0,
    'SIGNAL SQLSTATE ''45000'' SET MESSAGE_TEXT = ''V38 requires each user to own at most one broker account; resolve duplicate t_broker_account.user_id rows before migrating''',
    'SELECT 1');
PREPARE migration_guard FROM @sql;
EXECUTE migration_guard;
DEALLOCATE PREPARE migration_guard;

ALTER TABLE t_broker_account
    DROP INDEX idx_broker_account_user,
    ADD UNIQUE KEY uq_broker_account_user_id (user_id);
