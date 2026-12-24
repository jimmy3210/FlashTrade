CREATE TABLE `watchlists` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `symbol` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '股票代码',
  `broker_name` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `broker_synced_at` datetime(6) DEFAULT NULL,
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '自选排序',
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_watchlists_user_symbol` (`user_id`,`symbol`),
  KEY `idx_watchlists_user_id` (`user_id`),
  CONSTRAINT `fk_watchlists_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户自选股表';
