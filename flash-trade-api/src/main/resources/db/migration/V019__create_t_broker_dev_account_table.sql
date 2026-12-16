CREATE TABLE `t_broker_dev_account` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `broker_id` bigint NOT NULL,
  `app_key` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'AES-GCM encrypted developer App Key',
  `app_secret` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'AES-GCM encrypted developer App Secret',
  `is_active` tinyint(1) NOT NULL DEFAULT '1',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_dev_account_broker` (`broker_id`),
  CONSTRAINT `fk_dev_account_broker` FOREIGN KEY (`broker_id`) REFERENCES `t_broker` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='券商开发者账号（App Key / App Secret）';
