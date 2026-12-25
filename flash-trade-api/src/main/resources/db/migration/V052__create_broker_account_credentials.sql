CREATE TABLE `t_broker_account_credentials` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `broker_account_id` bigint NOT NULL,
  `api_environment` varchar(20) NOT NULL,
  `credential_type` varchar(30) NOT NULL,
  `credential_encrypted` text NOT NULL,
  `credential_fingerprint` varchar(64) NOT NULL,
  `validated_at` datetime(6) NULL,
  `updated_by` varchar(100) NULL,
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_broker_account_credential_environment_type`
    (`broker_account_id`, `api_environment`, `credential_type`),
  CONSTRAINT `fk_broker_account_credentials_account`
    FOREIGN KEY (`broker_account_id`) REFERENCES `t_broker_account` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='Encrypted broker account credentials scoped to account and environment';
