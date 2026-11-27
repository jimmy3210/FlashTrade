SET @admin_linked_account_count = (
    SELECT COUNT(*)
    FROM t_broker_account ba
    JOIN users u ON u.id = ba.user_id
    WHERE u.role IN (
        'ROLE_SUPER_ADMIN','ROLE_ADMIN','ROLE_COMPANY_ADMIN','ROLE_RISK_OPERATOR','ROLE_AUDITOR'
    )
);
SET @sql = IF(@admin_linked_account_count > 0,
    'SIGNAL SQLSTATE ''45000'' SET MESSAGE_TEXT = ''V29 refuses to migrate an admin identity that still owns a broker account''',
    'SELECT 1');
PREPARE migration_guard FROM @sql;
EXECUTE migration_guard;
DEALLOCATE PREPARE migration_guard;

CREATE TABLE admin_users (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    username VARCHAR(50) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(20) NOT NULL,
    company_id BIGINT NULL,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uq_admin_users_username (username),
    INDEX idx_admin_users_company_id (company_id),
    INDEX idx_admin_users_role (role),
    CONSTRAINT fk_admin_users_company FOREIGN KEY (company_id) REFERENCES t_company (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO admin_users (
    id, username, password_hash, role, company_id, enabled, created_at, updated_at
)
SELECT
    u.id,
    u.username,
    u.password_hash,
    u.role,
    u.company_id,
    CASE
        WHEN u.username = 'admin'
         AND u.password_hash = '$2b$12$Bq1kPAfI6MVuSkerk7Qx/OsxQOEhTcRrxX7G5MxpDw8vpDZmk9qnm'
        THEN 0
        ELSE u.enabled
    END,
    COALESCE(u.created_at, CURRENT_TIMESTAMP),
    COALESCE(u.updated_at, CURRENT_TIMESTAMP)
FROM users u
WHERE u.role IN (
    'ROLE_SUPER_ADMIN',
    'ROLE_ADMIN',
    'ROLE_COMPANY_ADMIN',
    'ROLE_RISK_OPERATOR',
    'ROLE_AUDITOR'
);

ALTER TABLE t_user_scope
    DROP FOREIGN KEY fk_scope_user,
    DROP INDEX idx_user_scope_user,
    ADD INDEX idx_admin_scope_user (user_id),
    ADD CONSTRAINT fk_scope_admin_user FOREIGN KEY (user_id) REFERENCES admin_users (id);

ALTER TABLE operation_log
    ADD COLUMN identity_type VARCHAR(16) NOT NULL DEFAULT 'UNKNOWN',
    ADD INDEX idx_operation_identity (identity_type, operator_id);

ALTER TABLE login_log
    ADD COLUMN identity_type VARCHAR(16) NOT NULL DEFAULT 'UNKNOWN',
    ADD INDEX idx_login_identity (identity_type, user_id);

ALTER TABLE api_call_log
    ADD COLUMN identity_type VARCHAR(16) NOT NULL DEFAULT 'UNKNOWN',
    ADD INDEX idx_api_call_identity (identity_type, user_id);

UPDATE operation_log SET identity_type = 'ADMIN' WHERE operator_id IS NOT NULL;
UPDATE login_log SET identity_type = 'ADMIN' WHERE user_id IN (SELECT id FROM admin_users);
UPDATE login_log SET identity_type = 'TRADER' WHERE user_id IN (SELECT id FROM users);
UPDATE api_call_log SET identity_type = 'ADMIN' WHERE user_id IN (SELECT id FROM admin_users);
UPDATE api_call_log SET identity_type = 'TRADER' WHERE user_id IN (SELECT id FROM users);

DELETE FROM users
WHERE role IN (
    'ROLE_SUPER_ADMIN',
    'ROLE_ADMIN',
    'ROLE_COMPANY_ADMIN',
    'ROLE_RISK_OPERATOR',
    'ROLE_AUDITOR'
);
