ALTER TABLE t_daily_pnl_stock
    MODIFY COLUMN net_quantity DECIMAL(20, 8) NOT NULL DEFAULT 0 COMMENT '当日在仓净数量',
    MODIFY COLUMN total_quantity DECIMAL(20, 8) NOT NULL DEFAULT 0 COMMENT '当日成交总数量（买+卖）';

ALTER TABLE t_position_history
    MODIFY COLUMN net_quantity DECIMAL(20, 8) NOT NULL DEFAULT 0 COMMENT '在仓净数量';
