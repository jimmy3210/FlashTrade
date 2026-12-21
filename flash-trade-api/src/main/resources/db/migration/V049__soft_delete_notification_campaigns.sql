ALTER TABLE `t_notification_campaign`
  ADD COLUMN `deleted_at` datetime(6) DEFAULT NULL COMMENT '通知计划删除时间';
