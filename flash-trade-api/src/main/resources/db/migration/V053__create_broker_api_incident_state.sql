CREATE TABLE `t_broker_api_incident_state` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `broker_name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `api_environment` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `incident_open` tinyint(1) NOT NULL DEFAULT '0',
  `failure_count` int NOT NULL DEFAULT '0',
  `failure_window_started_at` datetime(6) DEFAULT NULL,
  `recovery_success_count` int NOT NULL DEFAULT '0',
  `last_failure_category` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `incident_started_at` datetime(6) DEFAULT NULL,
  `last_failure_at` datetime(6) DEFAULT NULL,
  `recovered_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
    ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_broker_api_incident_scope` (`broker_name`, `api_environment`),
  KEY `idx_broker_api_incident_open` (`incident_open`, `updated_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='券商 API 故障通知状态，用于跨实例去重和自动恢复';
