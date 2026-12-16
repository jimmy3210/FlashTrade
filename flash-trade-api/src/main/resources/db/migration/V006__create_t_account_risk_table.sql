CREATE TABLE `t_account_risk` (
  `account_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '券商账户 ID',
  `risk_status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL / DISABLED / LIMITED / LIQUIDATED',
  `triggered_rule_id` bigint DEFAULT NULL COMMENT '触发的规则 ID',
  `triggered_at` datetime DEFAULT NULL COMMENT '触发时间',
  `operator_id` bigint DEFAULT NULL COMMENT '操作人（手动操作场景）',
  `note` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`account_id`),
  KEY `idx_account_risk_status` (`risk_status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='账户风控状态';
