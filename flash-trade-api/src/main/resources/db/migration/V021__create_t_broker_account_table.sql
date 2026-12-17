CREATE TABLE `t_broker_account` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `company_id` bigint NOT NULL,
  `broker_id` bigint NOT NULL,
  `account_no` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '券商内部账号',
  `account_type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'CASH' COMMENT 'CASH / MARGIN',
  `dev_account_id` bigint DEFAULT NULL COMMENT '对应的开发者账号',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / SUSPENDED / CLOSED',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `api_environment` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'API 环境：LIVE / SANDBOX',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_broker_account` (`broker_id`,`account_no`),
  KEY `fk_broker_account_dev` (`dev_account_id`),
  KEY `idx_broker_account_company` (`company_id`),
  CONSTRAINT `fk_broker_account_broker` FOREIGN KEY (`broker_id`) REFERENCES `t_broker` (`id`),
  CONSTRAINT `fk_broker_account_company` FOREIGN KEY (`company_id`) REFERENCES `t_company` (`id`),
  CONSTRAINT `fk_broker_account_dev` FOREIGN KEY (`dev_account_id`) REFERENCES `t_broker_dev_account` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户券商账户';
