-- TODO: This schema is Tastytrade Sandbox-specific; design separate broker credential models before extending support.
CREATE TABLE `t_tastytrade_sandbox_oauth_credentials` (
  `id` tinyint NOT NULL,
  `client_secret_encrypted` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'AES-GCM encrypted Sandbox OAuth Client Secret',
  `refresh_token_encrypted` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'AES-GCM encrypted Sandbox personal Grant Refresh Token',
  `validated_at` datetime(6) NOT NULL,
  `updated_by` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Encrypted Tastytrade Sandbox OAuth credentials';
