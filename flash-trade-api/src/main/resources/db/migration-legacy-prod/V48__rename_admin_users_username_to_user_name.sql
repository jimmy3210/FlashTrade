ALTER TABLE admin_users
    RENAME COLUMN username TO user_name,
    RENAME INDEX uq_admin_users_username TO uq_admin_users_user_name;
