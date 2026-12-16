CREATE TABLE `t_risk_rule` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '规则名称',
  `rule_type` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'POSITION_LIMIT / TRADE_VOLUME / CUSTOM',
  `threshold` decimal(18,4) DEFAULT NULL COMMENT '触发阈值',
  `scope_type` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '作用范围：COMPANY / GROUP / ACCOUNT',
  `scope_id` bigint DEFAULT NULL COMMENT '对应范围 ID',
  `action_on_trigger` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '触发动作：DISABLE / LIMIT / LIQUIDATE / NOTIFY',
  `is_active` tinyint(1) NOT NULL DEFAULT '1',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_risk_rule_active` (`is_active`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='风控规则';
