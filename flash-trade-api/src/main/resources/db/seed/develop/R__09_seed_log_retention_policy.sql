INSERT INTO log_retention_policy (log_type, retention_days, enabled)
VALUES
    ('OPERATION', 365, 1),
    ('LOGIN', 180, 1),
    ('API_CALL', 90, 1),
    ('SYSTEM_EVENT', 180, 1)
AS new_row
ON DUPLICATE KEY UPDATE
    retention_days = new_row.retention_days,
    enabled = new_row.enabled;
