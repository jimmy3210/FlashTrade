CREATE INDEX idx_trades_sync_cursor
    ON trades (user_id, account_id, broker_name, traded_at);
