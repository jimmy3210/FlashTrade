CREATE TABLE `t_broker_api_limit` (
  `broker_id` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `api_name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `max_symbols_per_request` int NOT NULL DEFAULT '30' COMMENT '单次批量请求最大 symbol 数',
  `qps_limit` int NOT NULL DEFAULT '2' COMMENT '每秒请求次数上限',
  PRIMARY KEY (`broker_id`,`api_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='券商 API 限流规则';
