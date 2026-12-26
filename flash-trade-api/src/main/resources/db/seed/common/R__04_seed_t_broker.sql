INSERT INTO t_broker (
    broker_code,
    broker_name,
    auth_type,
    is_active,
    mock_base_url,
    sandbox_base_url,
    production_base_url
)
VALUES
    ('binance_stocks', 'Binance Stocks', 'API_KEY', 1, NULL, NULL, 'https://api.binance.com'),
    ('etrade', 'E*TRADE', 'OAUTH1A', 1, NULL, NULL, 'https://api.etrade.com'),
    ('schwab', 'Charles Schwab', 'OAUTH2', 1, NULL, NULL, 'https://api.schwabapi.com/trader/v1'),
    ('tastytrade', 'Tastytrade', 'OAUTH2', 1, NULL, 'https://api.cert.tastyworks.com', 'https://api.tastyworks.com'),
    ('tradier', 'Tradier', 'ACCESS_TOKEN', 1, NULL, 'https://sandbox.tradier.com/v1', 'https://api.tradier.com/v1'),
    ('tastyworks', 'Tastyworks', 'API_KEY', 1, NULL, NULL, NULL)
AS new_row
ON DUPLICATE KEY UPDATE
    broker_name = new_row.broker_name,
    auth_type = new_row.auth_type,
    is_active = new_row.is_active,
    mock_base_url = COALESCE(new_row.mock_base_url, mock_base_url),
    sandbox_base_url = COALESCE(new_row.sandbox_base_url, sandbox_base_url),
    production_base_url = COALESCE(new_row.production_base_url, production_base_url);
