ALTER TABLE watchlists
    ADD COLUMN broker_synced_at DATETIME(6) NULL AFTER broker_name;
