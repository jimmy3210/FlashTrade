CREATE TABLE t_notification_campaign (
    id BIGINT NOT NULL AUTO_INCREMENT,
    title VARCHAR(100) NOT NULL,
    content VARCHAR(4000) NOT NULL,
    target_type VARCHAR(20) NOT NULL,
    target_id BIGINT NULL,
    scope_company_id BIGINT NULL,
    schedule_type VARCHAR(20) NOT NULL,
    starts_at DATETIME(6) NOT NULL,
    ends_at DATETIME(6) NULL,
    zone_id VARCHAR(64) NOT NULL,
    next_run_at DATETIME(6) NULL,
    active TINYINT(1) NOT NULL DEFAULT 1,
    created_by VARCHAR(50) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_notification_campaign_due (active, next_run_at),
    KEY idx_notification_campaign_scope (scope_company_id, created_at)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci;

CREATE TABLE t_user_notification (
    id BIGINT NOT NULL AUTO_INCREMENT,
    campaign_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    title VARCHAR(100) NOT NULL,
    content VARCHAR(4000) NOT NULL,
    scheduled_for DATETIME(6) NOT NULL,
    delivered_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    read_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_notification_occurrence (campaign_id, user_id, scheduled_for),
    KEY idx_user_notification_inbox (user_id, delivered_at, read_at),
    KEY idx_user_notification_retention (delivered_at),
    CONSTRAINT fk_user_notification_campaign
        FOREIGN KEY (campaign_id) REFERENCES t_notification_campaign (id),
    CONSTRAINT fk_user_notification_user
        FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci;
