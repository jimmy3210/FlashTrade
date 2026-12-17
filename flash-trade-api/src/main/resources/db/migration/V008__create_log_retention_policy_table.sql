CREATE TABLE `log_retention_policy` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '策略ID',
  `log_type` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '日志类型：OPERATION/LOGIN/API_CALL/SYSTEM_EVENT',
  `retention_days` int DEFAULT NULL COMMENT '保留天数',
  `archive_flag` tinyint(1) DEFAULT '1' COMMENT '是否归档旧日志',
  `updated_at` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_log_type` (`log_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='日志保留策略表';
