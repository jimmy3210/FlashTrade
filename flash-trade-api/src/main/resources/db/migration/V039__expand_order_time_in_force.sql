ALTER TABLE `orders`
  MODIFY COLUMN `time_in_force` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT 'DAY'
  COMMENT 'DAY/EXT/EXT OVERNIGHT/GTC/IOC/FOK';

ALTER TABLE `order_modifications`
  MODIFY COLUMN `original_time_in_force` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  MODIFY COLUMN `new_time_in_force` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL;
