ALTER TABLE `trades`
  ADD COLUMN `broker_account_id` bigint DEFAULT NULL AFTER `user_id`,
  DROP INDEX `uk_trades_external`,
  ADD UNIQUE KEY `uk_trades_account_external` (`broker_account_id`, `external_trade_id`, `broker_name`),
  ADD KEY `idx_trades_broker_account_id` (`broker_account_id`),
  ADD CONSTRAINT `fk_trades_broker_account`
    FOREIGN KEY (`broker_account_id`) REFERENCES `t_broker_account` (`id`);

UPDATE `trades` t
JOIN `t_broker_account` a ON a.account_no = t.account_id
JOIN `t_broker` b ON b.id = a.broker_id
JOIN `t_user_broker_account_binding` binding
  ON binding.broker_account_id = a.id
 AND binding.user_id = t.user_id
SET t.broker_account_id = a.id
WHERE UPPER(t.broker_name) IN (UPPER(b.broker_code), UPPER(b.broker_name));

RENAME TABLE `positions` TO `position_snapshot`;

ALTER TABLE `position_snapshot`
  ADD COLUMN `broker_account_id` bigint DEFAULT NULL AFTER `user_id`,
  ADD COLUMN `lifecycle_position_id` bigint DEFAULT NULL AFTER `broker_account_id`,
  ADD KEY `idx_position_snapshot_broker_account` (`broker_account_id`),
  ADD CONSTRAINT `fk_position_snapshot_broker_account`
    FOREIGN KEY (`broker_account_id`) REFERENCES `t_broker_account` (`id`);

UPDATE `position_snapshot` p
JOIN `t_broker_account` a ON a.account_no = p.account_id
JOIN `t_broker` b ON b.id = a.broker_id
JOIN `t_user_broker_account_binding` binding
  ON binding.broker_account_id = a.id
 AND binding.user_id = p.user_id
SET p.broker_account_id = a.id
WHERE UPPER(p.broker_name) IN (UPPER(b.broker_code), UPPER(b.broker_name));

CREATE TABLE `positions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `broker_account_id` bigint DEFAULT NULL,
  `account_id` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `symbol` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `lifecycle_key` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `status` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL,
  `quantity` decimal(15,4) NOT NULL DEFAULT '0.0000',
  `opening_quantity` decimal(15,4) NOT NULL DEFAULT '0.0000',
  `closed_quantity` decimal(15,4) NOT NULL DEFAULT '0.0000',
  `average_cost` decimal(15,4) NOT NULL DEFAULT '0.0000',
  `average_close_price` decimal(15,4) DEFAULT NULL,
  `realized_pnl` decimal(15,4) DEFAULT NULL,
  `remaining_open_commission` decimal(15,4) NOT NULL DEFAULT '0.0000',
  `current_price` decimal(15,4) DEFAULT NULL,
  `market_value` decimal(15,4) DEFAULT NULL,
  `unrealized_pnl` decimal(15,4) DEFAULT NULL,
  `broker_name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `opened_at` datetime(6) NOT NULL,
  `closed_at` datetime(6) DEFAULT NULL,
  `opening_source` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL,
  `closing_source` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `history_quality` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL,
  `opening_trade_id` bigint DEFAULT NULL,
  `closing_trade_id` bigint DEFAULT NULL,
  `last_trade_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_position_lifecycle_key` (`lifecycle_key`),
  KEY `idx_position_lifecycle_account` (`user_id`, `broker_account_id`, `symbol`, `status`),
  KEY `idx_position_lifecycle_open_trade` (`opening_trade_id`),
  KEY `idx_position_lifecycle_close_trade` (`closing_trade_id`),
  CONSTRAINT `fk_position_lifecycle_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
  CONSTRAINT `fk_position_lifecycle_broker_account`
    FOREIGN KEY (`broker_account_id`) REFERENCES `t_broker_account` (`id`),
  CONSTRAINT `fk_position_lifecycle_open_trade`
    FOREIGN KEY (`opening_trade_id`) REFERENCES `trades` (`id`),
  CONSTRAINT `fk_position_lifecycle_close_trade`
    FOREIGN KEY (`closing_trade_id`) REFERENCES `trades` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='按成交记录的仓位生命周期';

INSERT INTO `positions` (
  `user_id`, `broker_account_id`, `account_id`, `symbol`, `lifecycle_key`, `status`,
  `quantity`, `opening_quantity`, `closed_quantity`, `average_cost`, `realized_pnl`,
  `remaining_open_commission`, `current_price`, `market_value`, `unrealized_pnl`,
  `broker_name`, `opened_at`, `opening_source`, `history_quality`, `last_trade_at`
)
SELECT
  p.user_id, p.broker_account_id, p.account_id, p.symbol,
  CONCAT('snapshot-backfill:', p.id), 'OPEN',
  p.quantity, ABS(p.quantity), 0, p.average_cost, NULL,
  0, p.current_price, p.market_value, p.unrealized_pnl,
  p.broker_name, p.updated_at, 'SNAPSHOT_BACKFILL', 'PARTIAL', p.updated_at
FROM `position_snapshot` p;

UPDATE `position_snapshot` p
JOIN `positions` l ON l.lifecycle_key = CONCAT('snapshot-backfill:', p.id)
SET p.lifecycle_position_id = l.id;

ALTER TABLE `position_snapshot`
  ADD CONSTRAINT `fk_position_snapshot_lifecycle`
    FOREIGN KEY (`lifecycle_position_id`) REFERENCES `positions` (`id`);

CREATE TABLE `position_lifecycle_sync_state` (
  `broker_account_id` bigint NOT NULL,
  `last_processed_trade_id` bigint NOT NULL DEFAULT 0,
  `last_error_code` varchar(40) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`broker_account_id`),
  CONSTRAINT `fk_position_lifecycle_sync_account`
    FOREIGN KEY (`broker_account_id`) REFERENCES `t_broker_account` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='成交驱动持仓生命周期的同步游标';

INSERT INTO `position_lifecycle_sync_state` (`broker_account_id`, `last_processed_trade_id`)
SELECT a.id, COALESCE(MAX(t.id), 0)
FROM `t_broker_account` a
LEFT JOIN `trades` t ON t.broker_account_id = a.id
GROUP BY a.id;
