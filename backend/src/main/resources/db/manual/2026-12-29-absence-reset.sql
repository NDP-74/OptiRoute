-- Destructive: all existing absence requests, types and leave accounts are deleted.
BEGIN;

DELETE FROM absence_request;
DELETE FROM leave_account;
DELETE FROM absence_type;

ALTER TABLE absence_request DROP COLUMN IF EXISTS debited_account_id;
ALTER TABLE absence_request DROP COLUMN IF EXISTS debited_days;
DROP TABLE leave_account;
ALTER TABLE absence_type DROP COLUMN balance_kind;
ALTER TABLE absence_type ADD COLUMN paid boolean NOT NULL;

COMMIT;
