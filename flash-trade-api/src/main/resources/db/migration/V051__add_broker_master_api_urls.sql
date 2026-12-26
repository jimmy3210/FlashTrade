ALTER TABLE `t_broker`
  ADD COLUMN `mock_base_url` varchar(500) NULL,
  ADD COLUMN `sandbox_base_url` varchar(500) NULL,
  ADD COLUMN `production_base_url` varchar(500) NULL,
  ADD COLUMN `base_url_updated_at` datetime(6) NULL,
  ADD COLUMN `base_url_updated_by` varchar(100) NULL;
