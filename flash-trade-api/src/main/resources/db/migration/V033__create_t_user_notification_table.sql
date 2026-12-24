CREATE TABLE `t_user_notification` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `campaign_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  `title` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `content` varchar(4000) COLLATE utf8mb4_unicode_ci NOT NULL,
  `scheduled_for` datetime(6) NOT NULL,
  `delivered_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `read_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_notification_occurrence` (`campaign_id`,`user_id`,`scheduled_for`),
  KEY `idx_user_notification_inbox` (`user_id`,`delivered_at`,`read_at`),
  KEY `idx_user_notification_retention` (`delivered_at`),
  CONSTRAINT `fk_user_notification_campaign` FOREIGN KEY (`campaign_id`) REFERENCES `t_notification_campaign` (`id`),
  CONSTRAINT `fk_user_notification_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
