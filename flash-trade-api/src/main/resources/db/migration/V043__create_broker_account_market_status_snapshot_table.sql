CREATE TABLE `broker_account_market_status_snapshot` (
  `broker_account_id` bigint NOT NULL,
  `market_window` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL,
  `source_environment` varchar(16) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `snapshot_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`broker_account_id`),
  CONSTRAINT `fk_broker_account_market_status_snapshot_account`
    FOREIGN KEY (`broker_account_id`) REFERENCES `t_broker_account` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='当前券商账户市场时段展示快照';
