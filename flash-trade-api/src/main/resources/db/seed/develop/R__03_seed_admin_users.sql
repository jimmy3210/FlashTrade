INSERT INTO admin_users (user_name, password_hash, role, company_id, enabled)
SELECT 'ft_x7pL2mK9', '$2b$12$nU8udV8VODIgiE/WYeoEbOaCa63GksEtyuBgwQLkofEQygha1pJJS',
       'ROLE_SUPER_ADMIN', NULL, 1
WHERE NOT EXISTS (
    SELECT 1 FROM admin_users WHERE user_name = 'ft_x7pL2mK9'
);
