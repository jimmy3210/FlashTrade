ALTER TABLE users
    ADD COLUMN platform_fee_per_10000_shares_units BIGINT NULL
        COMMENT '用户平台费率，按每 10,000 股计，以 0.0001 美元为整数单位；NULL 使用系统默认费率';

UPDATE users
SET platform_fee_per_10000_shares_units = CAST(platform_fee_per_share * 100000000 AS SIGNED)
WHERE platform_fee_per_share IS NOT NULL;

ALTER TABLE users
    DROP COLUMN platform_fee_per_share;

ALTER TABLE trades
    ADD COLUMN platform_fee_rate_per_10000_shares_units BIGINT NULL
        COMMENT '成交时平台费率快照，按每 10,000 股计，以 0.0001 美元为整数单位';

UPDATE trades
SET platform_fee_rate_per_10000_shares_units =
        CAST(platform_fee_rate_per_share * 100000000 AS SIGNED)
WHERE platform_fee_rate_per_share IS NOT NULL;

ALTER TABLE trades
    DROP COLUMN platform_fee_rate_per_share;
