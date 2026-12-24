ALTER TABLE login_log
    RENAME COLUMN username TO user_name,
    RENAME INDEX idx_username TO idx_user_name;
