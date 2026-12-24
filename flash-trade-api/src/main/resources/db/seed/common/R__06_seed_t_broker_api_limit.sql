INSERT INTO t_broker_api_limit (broker_id, api_name, max_symbols_per_request, qps_limit)
VALUES
    ('schwab', 'GET_BATCH_MARKET_DATA', 30, 2),
    ('etrade', 'GET_BATCH_MARKET_DATA', 25, 1),
    ('tastyworks', 'GET_BATCH_MARKET_DATA', 30, 2)
AS new_row
ON DUPLICATE KEY UPDATE
    max_symbols_per_request = new_row.max_symbols_per_request,
    qps_limit = new_row.qps_limit;
