UPDATE `orders`
SET `failure_reason` = CASE
  WHEN `failure_reason_code` IN (
    'MARKET_CLOSED_OPENING_MARKET_ORDER',
    'INSUFFICIENT_BUYING_POWER',
    'REQUEST_RATE_LIMITED',
    'BROKER_CONNECTION_FAILED',
    'BROKER_UNAVAILABLE',
    'ACCOUNT_RISK_BLOCKED',
    'ACCOUNT_OPERATION_IN_PROGRESS',
    'ORDER_RECORD_UNAVAILABLE',
    'ORDER_CHECK_FAILED',
    'INVALID_ORDER',
    'BROKER_REJECTED'
  ) THEN `failure_reason_code`
  WHEN LOWER(COALESCE(`failure_reason`, '')) LIKE '%tif_no_after_hours_opening_market_orders%'
    OR LOWER(COALESCE(`failure_reason`, '')) LIKE '%market closed%'
    OR `failure_reason` LIKE '%美股休市%'
    THEN 'MARKET_CLOSED_OPENING_MARKET_ORDER'
  WHEN LOWER(COALESCE(`failure_reason`, '')) LIKE '%insufficient_buying_power%'
    OR LOWER(COALESCE(`failure_reason`, '')) LIKE '%insufficient buying power%'
    OR `failure_reason` LIKE '%购买力不足%'
    THEN 'INSUFFICIENT_BUYING_POWER'
  WHEN LOWER(COALESCE(`failure_reason`, '')) LIKE '%too_many_requests%'
    OR LOWER(COALESCE(`failure_reason`, '')) LIKE '%rate limit%'
    OR `failure_reason` LIKE '%请求频率过高%'
    OR `failure_reason` LIKE '%请求太频繁%'
    THEN 'REQUEST_RATE_LIMITED'
  WHEN LOWER(COALESCE(`failure_reason`, '')) LIKE '%connection refused%'
    OR LOWER(COALESCE(`failure_reason`, '')) LIKE '%connection timed out%'
    OR `failure_reason` LIKE '%无法连接%'
    OR `failure_reason` LIKE '%连接失败%'
    OR `failure_reason` LIKE '%连接不可用%'
    OR `failure_reason` LIKE '%未能连接%'
    THEN 'BROKER_CONNECTION_FAILED'
  WHEN LOWER(COALESCE(`failure_reason`, '')) LIKE '%service unavailable%'
    OR LOWER(COALESCE(`failure_reason`, '')) LIKE '%upstream%'
    OR `failure_reason` LIKE '%服务暂时不可用%'
    OR `failure_reason` LIKE '%预检服务异常%'
    THEN 'BROKER_UNAVAILABLE'
  WHEN `failure_reason` LIKE '%风控禁止%'
    OR `failure_reason` LIKE '%账户已被风控%'
    THEN 'ACCOUNT_RISK_BLOCKED'
  WHEN `failure_reason` LIKE '%一键平仓%'
    OR `failure_reason` LIKE '%执行其他交易操作%'
    OR `failure_reason` LIKE '%操作正在进行%'
    THEN 'ACCOUNT_OPERATION_IN_PROGRESS'
  WHEN `failure_reason` LIKE '%订单记录无法保存%'
    OR `failure_reason` LIKE '%订单记录暂时无法保存%'
    THEN 'ORDER_RECORD_UNAVAILABLE'
  WHEN `failure_reason` LIKE '%下单前检查%'
    OR `failure_reason` LIKE '%订单预检%'
    OR `failure_reason` LIKE '%订单预览失败%'
    OR LOWER(COALESCE(`failure_reason`, '')) LIKE '%preflight%'
    THEN 'ORDER_CHECK_FAILED'
  WHEN `failure_reason` LIKE '%订单参数无效%'
    OR `failure_reason` LIKE '%订单信息无效%'
    OR LOWER(COALESCE(`failure_reason`, '')) LIKE '%invalid order%'
    THEN 'INVALID_ORDER'
  WHEN NULLIF(TRIM(`failure_reason`), '') IS NOT NULL THEN 'BROKER_REJECTED'
  ELSE NULL
END;

ALTER TABLE `orders`
  DROP COLUMN `failure_reason_code`,
  MODIFY COLUMN `failure_reason` varchar(64) DEFAULT NULL COMMENT '订单失败原因代码';
