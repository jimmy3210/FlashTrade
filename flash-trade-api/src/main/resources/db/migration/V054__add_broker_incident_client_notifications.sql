ALTER TABLE `t_notification_campaign`
  MODIFY COLUMN `target_type` varchar(40) COLLATE utf8mb4_unicode_ci NOT NULL;

ALTER TABLE `t_broker_api_incident_state`
  ADD COLUMN `outage_notification_campaign_id` bigint DEFAULT NULL
    COMMENT '当前未恢复故障通知活动 ID';

CREATE TABLE `t_broker_api_incident_recipient` (
  `broker_name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `api_environment` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `user_id` bigint NOT NULL,
  `created_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`broker_name`, `api_environment`, `user_id`),
  KEY `idx_broker_api_incident_recipient_user` (`user_id`),
  CONSTRAINT `fk_broker_api_incident_recipient_user`
    FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='当前券商 API 故障通知的客户端收件人';
