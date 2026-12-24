CREATE TABLE `t_broker_account_permission` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `account_id` bigint NOT NULL,
  `permission` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'TRADE / READ_ONLY / MARKET_DATA',
  `granted_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_account_permission` (`account_id`,`permission`),
  CONSTRAINT `fk_bap_account` FOREIGN KEY (`account_id`) REFERENCES `t_broker_account` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='券商账户权限';
