INSERT INTO t_broker_api (
    broker_id,
    api_name,
    http_method,
    rate_limit_per_sec,
    rate_limit_per_min
)
VALUES
    ('binance_stocks', 'GET_BATCH_MARKET_DATA', 'GET', 1, 60),
    ('binance_stocks', 'GET_ORDERS', 'GET', 1, 60),
    ('binance_stocks', 'GET_TRADES', 'GET', 1, 60),
    ('binance_stocks', 'PLACE_ORDER', 'POST', 1, 200),
    ('binance_stocks', 'CANCEL_ORDER', 'POST', 1, 60),
    ('schwab', 'GET_BATCH_MARKET_DATA', 'GET', 2, 120),
    ('schwab', 'GET_POSITIONS', 'GET', 2, 120),
    ('schwab', 'GET_ORDERS', 'GET', 2, 120),
    ('schwab', 'PLACE_ORDER', 'POST', 1, 60),
    ('schwab', 'CANCEL_ORDER', 'DELETE', 1, 60),
    ('etrade', 'GET_BATCH_MARKET_DATA', 'GET', 1, 60),
    ('etrade', 'GET_POSITIONS', 'GET', 1, 60),
    ('etrade', 'GET_ORDERS', 'GET', 1, 60),
    ('etrade', 'PLACE_ORDER', 'POST', 1, 30),
    ('etrade', 'CANCEL_ORDER', 'DELETE', 1, 30),
    ('tastyworks', 'GET_BATCH_MARKET_DATA', 'GET', 2, 120),
    ('tastyworks', 'GET_POSITIONS', 'GET', 2, 120),
    ('tastyworks', 'GET_ORDERS', 'GET', 2, 120),
    ('tastyworks', 'PLACE_ORDER', 'POST', 1, 60),
    ('tastyworks', 'CANCEL_ORDER', 'DELETE', 1, 60)
AS new_row
ON DUPLICATE KEY UPDATE
    http_method = new_row.http_method,
    rate_limit_per_sec = new_row.rate_limit_per_sec,
    rate_limit_per_min = new_row.rate_limit_per_min,
    is_active = 1;
