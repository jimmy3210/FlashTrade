ALTER TABLE `orders`
  ADD COLUMN `failure_reason_code` varchar(64) DEFAULT NULL COMMENT '订单失败原因代码';
