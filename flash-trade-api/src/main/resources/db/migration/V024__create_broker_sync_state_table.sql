CREATE TABLE `broker_sync_state` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `broker_account_id` bigint NOT NULL,
  `data_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'ORDERS or POSITIONS',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'RUNNING, SUCCESS, or FAILED',
  `last_attempt_at` datetime(6) DEFAULT NULL,
  `last_success_at` datetime(6) DEFAULT NULL,
  `last_error_code` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_broker_sync_state_account_type` (`broker_account_id`,`data_type`),
  CONSTRAINT `fk_broker_sync_state_account` FOREIGN KEY (`broker_account_id`) REFERENCES `t_broker_account` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='券商账户订单和持仓快照同步状态';
