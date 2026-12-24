INSERT INTO t_broker (broker_code, broker_name, auth_type, is_active)
VALUES
    ('etrade', 'E*TRADE', 'OAUTH1A', 1),
    ('schwab', 'Charles Schwab', 'OAUTH2', 1),
    ('tastytrade', 'Tastytrade', 'OAUTH2', 1),
    ('tastyworks', 'Tastyworks', 'API_KEY', 1)
AS new_row
ON DUPLICATE KEY UPDATE
    broker_name = new_row.broker_name,
    auth_type = new_row.auth_type,
    is_active = new_row.is_active;
