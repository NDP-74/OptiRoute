-- Destructive: resets the absence module and deletes all its existing data.
-- Stop the backend and back up the database before running this script.
BEGIN;

DELETE FROM absence_request;
DELETE FROM absence_type;

ALTER TABLE absence_request DROP COLUMN IF EXISTS debited_account_id;
ALTER TABLE absence_request DROP COLUMN IF EXISTS debited_days;
ALTER TABLE absence_request DROP COLUMN IF EXISTS updated_at;
ALTER TABLE absence_request DROP COLUMN IF EXISTS decided_at;
ALTER TABLE absence_request DROP COLUMN IF EXISTS decided_by_user_id;
ALTER TABLE absence_request ADD COLUMN IF NOT EXISTS created_at timestamptz NOT NULL;
ALTER TABLE absence_request ALTER COLUMN created_at SET NOT NULL;

DROP TABLE IF EXISTS leave_account;
ALTER TABLE absence_type DROP COLUMN IF EXISTS balance_kind;
ALTER TABLE absence_type DROP COLUMN IF EXISTS active;
ALTER TABLE absence_type DROP COLUMN IF EXISTS created_at;
ALTER TABLE absence_type DROP COLUMN IF EXISTS updated_at;
ALTER TABLE absence_type ADD COLUMN IF NOT EXISTS paid boolean NOT NULL;

COMMIT;
