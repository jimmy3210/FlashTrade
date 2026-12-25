INSERT INTO `t_broker` (
    `broker_code`,
    `broker_name`,
    `auth_type`,
    `is_active`,
    `sandbox_base_url`,
    `production_base_url`
)
SELECT
    'tradier',
    'Tradier',
    'ACCESS_TOKEN',
    1,
    'https://sandbox.tradier.com/v1',
    'https://api.tradier.com/v1'
WHERE NOT EXISTS (
    SELECT 1
    FROM `t_broker`
    WHERE `broker_code` = 'tradier'
);
