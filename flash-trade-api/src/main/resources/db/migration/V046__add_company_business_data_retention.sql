ALTER TABLE `t_company`
  ADD COLUMN `data_retention_days` smallint NOT NULL DEFAULT '90'
    COMMENT '公司级业务数据保留天数：90/120/180',
  ADD COLUMN `data_retention_updated_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
    COMMENT '公司级业务数据保留期限修改时间',
  ADD CONSTRAINT `chk_company_data_retention_days`
    CHECK (`data_retention_days` IN (90, 120, 180));
