CREATE TABLE `broker_account_balance_snapshot` (
  `broker_account_id` bigint NOT NULL,
  `cash_balance` decimal(24,8) DEFAULT NULL,
  `buying_power` decimal(24,8) DEFAULT NULL,
  `net_liquidating_value` decimal(24,8) DEFAULT NULL,
  `source_environment` varchar(16) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `snapshot_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`broker_account_id`),
  CONSTRAINT `fk_broker_account_balance_snapshot_account`
    FOREIGN KEY (`broker_account_id`) REFERENCES `t_broker_account` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='当前券商账户余额读模型';
