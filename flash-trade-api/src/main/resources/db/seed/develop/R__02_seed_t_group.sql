SET @company_id = (
    SELECT id FROM t_company WHERE name = 'Default Management Company' LIMIT 1
);

INSERT INTO t_group (company_id, name, is_active)
SELECT @company_id, 'Management Group', 1
WHERE @company_id IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM t_group WHERE company_id = @company_id AND name = 'Management Group'
);
