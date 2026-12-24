ALTER TABLE `t_notification_campaign`
  ADD COLUMN `last_dispatched_at` datetime(6) DEFAULT NULL COMMENT '最近一次通知调度时间',
  ADD COLUMN `last_recipient_count` int unsigned DEFAULT NULL COMMENT '最近一次创建的收件人通知数';

UPDATE `t_notification_campaign` campaign
JOIN (
  SELECT notification.campaign_id,
         notification.scheduled_for,
         COUNT(*) AS recipient_count,
         MAX(notification.delivered_at) AS dispatched_at
    FROM `t_user_notification` notification
    JOIN (
      SELECT campaign_id, MAX(scheduled_for) AS latest_scheduled_for
        FROM `t_user_notification`
       GROUP BY campaign_id
    ) latest
      ON latest.campaign_id = notification.campaign_id
     AND latest.latest_scheduled_for = notification.scheduled_for
   GROUP BY notification.campaign_id, notification.scheduled_for
) dispatch
  ON dispatch.campaign_id = campaign.id
SET campaign.last_dispatched_at = dispatch.dispatched_at,
    campaign.last_recipient_count = dispatch.recipient_count;
