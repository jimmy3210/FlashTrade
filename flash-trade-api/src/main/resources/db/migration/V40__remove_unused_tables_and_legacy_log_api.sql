SET @obsolete_row_count = (
    (SELECT COUNT(*) FROM user_settings) +
    (SELECT COUNT(*) FROM session_tokens) +
    (SELECT COUNT(*) FROM order_previews) +
    (SELECT COUNT(*) FROM order_daily_summary) +
    (SELECT COUNT(*) FROM t_user_scope) +
    (SELECT COUNT(*) FROM t_api_log) +
    (SELECT COUNT(*) FROM t_error_log) +
    (SELECT COUNT(*) FROM t_ws_log) +
    (SELECT COUNT(*) FROM t_login_log) +
    (SELECT COUNT(*) FROM t_operation_log)
);
SET @sql = IF(@obsolete_row_count > 0,
    'SIGNAL SQLSTATE ''45000'' SET MESSAGE_TEXT = ''V40 refuses to drop non-empty unused tables; archive and review their data first''',
    'SELECT 1');
PREPARE migration_guard FROM @sql;
EXECUTE migration_guard;
DEALLOCATE PREPARE migration_guard;

DROP EVENT IF EXISTS cleanup_expired_previews;

DROP TABLE
    user_settings,
    session_tokens,
    order_previews,
    order_daily_summary,
    t_user_scope,
    t_api_log,
    t_error_log,
    t_ws_log,
    t_login_log,
    t_operation_log;
