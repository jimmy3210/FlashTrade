ALTER TABLE `log_retention_policy`
  ADD COLUMN `enabled` tinyint(1) NOT NULL DEFAULT '1' AFTER `retention_days`,
  DROP COLUMN `archive_flag`;

INSERT INTO `log_retention_policy` (`log_type`, `retention_days`, `enabled`)
VALUES
  ('OPERATION', 365, 1),
  ('LOGIN', 180, 1),
  ('API_CALL', 90, 1),
  ('SYSTEM_EVENT', 180, 1)
ON DUPLICATE KEY UPDATE `enabled` = VALUES(`enabled`);

CREATE TABLE `log_retention_schedule` (
  `id` tinyint NOT NULL,
  `archive_retention_days` int NOT NULL DEFAULT '360',
  `start_time` time NOT NULL DEFAULT '02:00:00',
  `stop_time` time NOT NULL DEFAULT '03:45:00',
  `time_zone` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'America/New_York',
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='全局日志归档和清理调度';

INSERT INTO `log_retention_schedule`
  (`id`, `archive_retention_days`, `start_time`, `stop_time`, `time_zone`)
VALUES
  (1, 360, '02:00:00', '03:45:00', 'America/New_York');

CREATE TABLE `operation_log_archive` LIKE `operation_log`;
ALTER TABLE `operation_log_archive`
  ADD COLUMN `archived_at` datetime(6) NOT NULL,
  ADD KEY `idx_operation_log_archive_archived_at` (`archived_at`);

CREATE TABLE `login_log_archive` LIKE `login_log`;
ALTER TABLE `login_log_archive`
  ADD COLUMN `archived_at` datetime(6) NOT NULL,
  ADD KEY `idx_login_log_archive_archived_at` (`archived_at`);

CREATE TABLE `api_call_log_archive` LIKE `api_call_log`;
ALTER TABLE `api_call_log_archive`
  ADD COLUMN `archived_at` datetime(6) NOT NULL,
  ADD KEY `idx_api_call_log_archive_archived_at` (`archived_at`);

CREATE TABLE `system_event_log_archive` LIKE `system_event_log`;
ALTER TABLE `system_event_log_archive`
  ADD COLUMN `archived_at` datetime(6) NOT NULL,
  ADD KEY `idx_system_event_log_archive_archived_at` (`archived_at`);
