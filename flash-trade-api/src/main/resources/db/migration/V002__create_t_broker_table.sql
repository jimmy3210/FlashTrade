CREATE TABLE `t_broker` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `broker_code` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '内部标识（如 schwab / etrade）',
  `broker_name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '显示名称',
  `auth_type` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '授权类型：OAUTH2 / OAUTH1A / API_KEY',
  `is_active` tinyint(1) NOT NULL DEFAULT '1',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_broker_code` (`broker_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='券商基础信息';
