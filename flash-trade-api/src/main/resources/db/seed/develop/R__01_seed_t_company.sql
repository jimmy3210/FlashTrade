INSERT INTO t_company (name, is_active)
SELECT 'Default Management Company', 1
WHERE NOT EXISTS (
    SELECT 1 FROM t_company WHERE name = 'Default Management Company'
);
