CREATE TABLE `t_user_broker_account_binding` (
  `user_id` bigint NOT NULL,
  `broker_account_id` bigint NOT NULL,
  PRIMARY KEY (`user_id`),
  UNIQUE KEY `uq_user_broker_account_binding_account` (`broker_account_id`),
  CONSTRAINT `fk_user_broker_account_binding_account` FOREIGN KEY (`broker_account_id`) REFERENCES `t_broker_account` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_user_broker_account_binding_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
