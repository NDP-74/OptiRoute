BEGIN;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM pg_attribute
        WHERE attrelid = 'users'::regclass AND attname = 'email'
          AND attnum > 0 AND NOT attisdropped
    ) AND NOT EXISTS (
        SELECT 1 FROM pg_attribute
        WHERE attrelid = 'users'::regclass AND attname = 'login'
          AND attnum > 0 AND NOT attisdropped
    ) THEN
        ALTER TABLE users RENAME COLUMN email TO login;
    ELSIF EXISTS (
        SELECT 1 FROM pg_attribute
        WHERE attrelid = 'users'::regclass AND attname = 'email'
          AND attnum > 0 AND NOT attisdropped
    ) THEN
        RAISE EXCEPTION 'Les colonnes users.email et users.login existent toutes deux.';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_attribute
        WHERE attrelid = 'users'::regclass AND attname = 'login'
          AND attnum > 0 AND NOT attisdropped
    ) THEN
        RAISE EXCEPTION 'La colonne users.login est introuvable.';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_attribute
        WHERE attrelid = 'driver'::regclass AND attname = 'login'
          AND attnum > 0 AND NOT attisdropped
    ) THEN
        RAISE EXCEPTION 'La colonne driver.login est introuvable.';
    END IF;

    IF EXISTS (
        SELECT 1 FROM driver d JOIN users u ON u.login = d.login
    ) THEN
        RAISE EXCEPTION 'Un login chauffeur existe déjà dans users.login. Résoudre le conflit avant migration.';
    END IF;
END $$;

ALTER TABLE users ADD COLUMN IF NOT EXISTS role varchar(20);
UPDATE users SET role = 'OPERATOR' WHERE role IS NULL;
ALTER TABLE users ALTER COLUMN role SET DEFAULT 'OPERATOR';
ALTER TABLE users ALTER COLUMN role SET NOT NULL;
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'users'::regclass AND conname = 'users_role_valid'
    ) THEN
        ALTER TABLE users ADD CONSTRAINT users_role_valid CHECK (role IN ('DRIVER', 'OPERATOR'));
    END IF;
END $$;
ALTER TABLE users ALTER COLUMN password DROP NOT NULL;

ALTER TABLE driver ADD COLUMN IF NOT EXISTS user_id bigint;

INSERT INTO users (login, password, role, first_name, last_name, created_at)
SELECT d.login, NULL, 'DRIVER', d.first_name, d.last_name, CURRENT_TIMESTAMP
FROM driver d;

UPDATE driver d
SET user_id = u.id
FROM users u
WHERE u.login = d.login AND u.role = 'DRIVER';

ALTER TABLE driver ALTER COLUMN user_id SET NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_driver_user_id ON driver (user_id);
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'driver'::regclass AND conname = 'fk_driver_user'
    ) THEN
        ALTER TABLE driver ADD CONSTRAINT fk_driver_user
            FOREIGN KEY (user_id) REFERENCES users(id);
    END IF;
END $$;

ALTER TABLE driver DROP COLUMN login;

COMMIT;
