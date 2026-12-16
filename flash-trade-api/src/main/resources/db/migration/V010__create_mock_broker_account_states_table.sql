CREATE TABLE `mock_broker_account_states` (
  `broker_name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `account_id` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `state_json` longtext COLLATE utf8mb4_unicode_ci NOT NULL,
  `updated_at` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`broker_name`,`account_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
