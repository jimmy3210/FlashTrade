DROP TABLE IF EXISTS `t_tastytrade_sandbox_oauth_credentials`;
DROP TABLE IF EXISTS `t_broker_runtime_config`;

CREATE TABLE `t_tastytrade_account_oauth_credentials` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `broker_account_id` bigint NOT NULL,
  `api_environment` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'SANDBOX / LIVE',
  `client_secret_encrypted` text COLLATE utf8mb4_unicode_ci NOT NULL,
  `refresh_token_encrypted` text COLLATE utf8mb4_unicode_ci NOT NULL,
  `validated_at` datetime(6) NOT NULL,
  `updated_by` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_tastytrade_account_oauth_environment` (`broker_account_id`, `api_environment`),
  CONSTRAINT `fk_tastytrade_account_oauth_account`
    FOREIGN KEY (`broker_account_id`) REFERENCES `t_broker_account` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='Encrypted Tastytrade OAuth credentials scoped to a broker account and environment';
