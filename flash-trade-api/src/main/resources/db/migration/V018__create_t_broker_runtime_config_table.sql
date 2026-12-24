CREATE TABLE `t_broker_runtime_config` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `broker_name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '内部券商标识，与 BrokerClient.getBrokerName() 一致',
  `mode` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PRODUCTION' COMMENT '运行模式：MOCK / SANDBOX / PRODUCTION',
  `base_url` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '自定义 API 基础 URL，若为空使用默认配置',
  `mock_enabled` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否启用 Mock 模式',
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_broker_runtime_config_broker` (`broker_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='券商运行时模式与 API URL 定制配置';
