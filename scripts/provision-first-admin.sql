\set ON_ERROR_STOP on
\if :{?account_id}
\else
    \prompt 'Verified numeric account ID ' account_id
\endif

BEGIN ISOLATION LEVEL READ COMMITTED;

-- Use the same lock as the application before checking existing grants.
SELECT code FROM roles WHERE code = 'ADMIN' FOR UPDATE;

WITH first_grant AS (
    INSERT INTO user_roles (user_id, role_id)
    SELECT u.id, admin_role.id
    FROM users u
    CROSS JOIN roles admin_role
    WHERE u.id = :'account_id'::bigint AND u.enabled AND admin_role.code = 'ADMIN'
      AND NOT EXISTS (SELECT 1 FROM user_roles WHERE role_id = admin_role.id)
    RETURNING user_id
)
UPDATE users u
SET updated_at = GREATEST(clock_timestamp(), u.updated_at + INTERVAL '1 microsecond')
FROM first_grant
WHERE u.id = first_grant.user_id
RETURNING u.id AS provisioned_account_id
\gset

COMMIT;
\echo Granted ADMIN to account :provisioned_account_id
