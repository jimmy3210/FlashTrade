CREATE TABLE `t_position_history` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `broker_account_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '券商账户 ID',
  `broker_name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '券商标识',
  `symbol` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '股票代码',
  `snapshot_date` date NOT NULL COMMENT '快照日期',
  `net_quantity` decimal(20,8) NOT NULL DEFAULT '0.00000000' COMMENT '在仓净数量',
  `avg_cost` decimal(18,4) NOT NULL DEFAULT '0.0000' COMMENT '加权平均成本',
  `realized_pnl` decimal(18,4) NOT NULL DEFAULT '0.0000' COMMENT '累计已实现盈亏',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_position_history` (`broker_account_id`,`symbol`,`snapshot_date`),
  KEY `idx_ph_date` (`snapshot_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='隔夜持仓滚存快照';
