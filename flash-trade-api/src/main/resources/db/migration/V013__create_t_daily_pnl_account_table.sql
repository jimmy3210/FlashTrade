CREATE TABLE `t_daily_pnl_account` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `broker_account_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '券商账户 ID',
  `broker_name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '券商标识',
  `snapshot_date` date NOT NULL COMMENT '快照日期',
  `total_pnl` decimal(18,4) NOT NULL DEFAULT '0.0000' COMMENT '账户总盈亏',
  `total_realized_pnl` decimal(18,4) NOT NULL DEFAULT '0.0000' COMMENT '账户总已实现盈亏',
  `total_market_value` decimal(18,4) NOT NULL DEFAULT '0.0000' COMMENT '账户总市值',
  `total_cost` decimal(18,4) NOT NULL DEFAULT '0.0000' COMMENT '账户总持仓成本',
  `position_count` int NOT NULL DEFAULT '0' COMMENT '持仓股票数',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_daily_pnl_account` (`broker_account_id`,`snapshot_date`),
  KEY `idx_account_date` (`broker_account_id`,`snapshot_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='每日账户总盈亏快照';
