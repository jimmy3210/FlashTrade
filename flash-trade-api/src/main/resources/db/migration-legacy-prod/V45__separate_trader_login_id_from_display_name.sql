ALTER TABLE users
    ADD COLUMN user_id VARCHAR(50) NULL AFTER id;

UPDATE users
SET user_id = username
WHERE user_id IS NULL;

ALTER TABLE users
    MODIFY COLUMN user_id VARCHAR(50) NOT NULL,
    DROP INDEX uk_users_username,
    ADD UNIQUE KEY uk_users_user_id (user_id);
