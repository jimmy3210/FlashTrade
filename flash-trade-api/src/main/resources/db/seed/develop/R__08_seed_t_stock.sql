INSERT INTO t_stock (stock_code, stock_name, exchange)
VALUES
    ('AAPL', 'Apple Inc.', 'NASDAQ'),
    ('MSFT', 'Microsoft Corporation', 'NASDAQ'),
    ('AMZN', 'Amazon.com Inc.', 'NASDAQ'),
    ('NVDA', 'NVIDIA Corporation', 'NASDAQ'),
    ('TSLA', 'Tesla Inc.', 'NASDAQ'),
    ('GOOGL', 'Alphabet Inc.', 'NASDAQ'),
    ('META', 'Meta Platforms Inc.', 'NASDAQ'),
    ('SPY', 'SPDR S&P 500 ETF Trust', 'NYSE'),
    ('QQQ', 'Invesco QQQ Trust', 'NASDAQ'),
    ('BRK.B', 'Berkshire Hathaway Inc. Class B', 'NYSE')
AS new_row
ON DUPLICATE KEY UPDATE
    stock_name = new_row.stock_name,
    exchange = new_row.exchange,
    is_active = 1;
