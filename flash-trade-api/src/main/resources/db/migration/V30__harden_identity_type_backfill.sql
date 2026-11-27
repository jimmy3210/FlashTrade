UPDATE login_log l
SET l.identity_type = 'UNKNOWN'
WHERE l.user_id IS NOT NULL
  AND l.identity_type = 'TRADER'
  AND EXISTS (SELECT 1 FROM users u WHERE u.id = l.user_id)
  AND EXISTS (SELECT 1 FROM admin_users au WHERE au.id = l.user_id);

UPDATE login_log l
SET l.identity_type = 'ADMIN'
WHERE l.user_id IS NOT NULL
  AND l.identity_type = 'UNKNOWN'
  AND l.login_method LIKE '%WEB%'
  AND EXISTS (SELECT 1 FROM admin_users au WHERE au.id = l.user_id);

UPDATE api_call_log a
SET a.identity_type = 'UNKNOWN'
WHERE a.user_id IS NOT NULL
  AND a.identity_type = 'TRADER'
  AND EXISTS (SELECT 1 FROM users u WHERE u.id = a.user_id)
  AND EXISTS (SELECT 1 FROM admin_users au WHERE au.id = a.user_id);

UPDATE api_call_log a
SET a.identity_type = 'ADMIN'
WHERE a.user_id IS NOT NULL
  AND a.identity_type = 'UNKNOWN'
  AND a.endpoint LIKE '/api/v1/admin%'
  AND EXISTS (SELECT 1 FROM admin_users au WHERE au.id = a.user_id);
