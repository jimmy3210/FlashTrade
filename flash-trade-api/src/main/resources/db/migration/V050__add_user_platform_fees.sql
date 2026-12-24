ALTER TABLE users
    ADD COLUMN platform_fee_per_share DECIMAL(12, 8) NULL
        COMMENT '用户平台手续费覆盖费率，NULL 使用系统默认费率';

ALTER TABLE trades
    ADD COLUMN platform_fee_rate_per_share DECIMAL(12, 8) NULL
        COMMENT '成交时适用的平台手续费单价快照',
    ADD COLUMN platform_fee DECIMAL(18, 8) NULL
        COMMENT '成交时计算的平台手续费金额快照';
