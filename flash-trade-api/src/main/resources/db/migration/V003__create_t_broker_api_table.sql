CREATE TABLE `t_broker_api` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `broker_id` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '券商标识（对应 t_broker.broker_code）',
  `api_name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'API 名称（如 GET_BATCH_MARKET_DATA）',
  `endpoint_url` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'API 端点 URL',
  `http_method` varchar(10) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'HTTP 方法：GET / POST / DELETE',
  `rate_limit_per_sec` int DEFAULT NULL COMMENT '每秒请求上限',
  `rate_limit_per_min` int DEFAULT NULL COMMENT '每分钟请求上限',
  `auth_type` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '授权类型',
  `is_active` tinyint(1) NOT NULL DEFAULT '1',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_broker_api` (`broker_id`,`api_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='券商 API 定义';
