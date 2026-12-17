CREATE TABLE `t_stock` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `stock_code` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '股票代码（如 AAPL）',
  `stock_name` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '股票名称',
  `exchange` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '交易所（NYSE / NASDAQ / etc.）',
  `is_active` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否在白名单中',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_stock_code` (`stock_code`),
  KEY `idx_is_active` (`is_active`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='股票基础数据表（白名单）';
