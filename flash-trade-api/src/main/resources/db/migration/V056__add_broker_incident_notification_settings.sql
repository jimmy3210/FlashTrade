CREATE TABLE `t_broker_api_incident_notification_settings` (
  `id` tinyint unsigned NOT NULL,
  `enabled` tinyint(1) NOT NULL DEFAULT '0',
  `updated_by` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'SYSTEM',
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
    ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='自动券商故障客户端通知全局设置';

INSERT INTO `t_broker_api_incident_notification_settings` (`id`, `enabled`, `updated_by`)
VALUES (1, 0, 'SYSTEM');

CREATE TABLE `t_broker_api_incident_notification_company` (
  `company_id` bigint NOT NULL,
  PRIMARY KEY (`company_id`),
  CONSTRAINT `fk_broker_incident_notification_company`
    FOREIGN KEY (`company_id`) REFERENCES `t_company` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='自动券商故障通知目标公司';
