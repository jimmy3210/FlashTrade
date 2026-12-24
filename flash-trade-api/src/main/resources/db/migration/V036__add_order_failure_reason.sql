ALTER TABLE `orders`
  ADD COLUMN `failure_reason` varchar(500) DEFAULT NULL COMMENT '订单失败原因';
