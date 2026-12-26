ALTER TABLE `t_broker_api_incident_state`
  ADD COLUMN `recovery_success_started_at` datetime(6) DEFAULT NULL
    COMMENT '当前连续成功恢复确认的起始时间';
