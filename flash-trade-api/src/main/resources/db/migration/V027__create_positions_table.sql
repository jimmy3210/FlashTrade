CREATE TABLE `positions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `account_id` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `symbol` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '证券代码',
  `quantity` decimal(15,4) NOT NULL DEFAULT '0.0000' COMMENT '持仓数量',
  `average_cost` decimal(15,4) NOT NULL DEFAULT '0.0000' COMMENT '平均成本价',
  `current_price` decimal(15,4) DEFAULT NULL COMMENT '当前价格',
  `market_value` decimal(15,4) DEFAULT NULL COMMENT '市值',
  `unrealized_pnl` decimal(15,4) DEFAULT NULL COMMENT '未实现盈亏',
  `broker_name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '券商标识',
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_positions` (`user_id`,`account_id`,`symbol`,`broker_name`),
  CONSTRAINT `fk_positions_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='持仓信息表';
