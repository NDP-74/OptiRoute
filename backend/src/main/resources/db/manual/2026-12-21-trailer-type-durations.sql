-- Active: 1791814688800@@127.0.0.1@5432@optiroute
BEGIN;

DO $$
DECLARE
    old_column text;
    new_column text;
BEGIN
    FOR old_column, new_column IN
        VALUES ('loading_duration_minutes', 'loading_duration'),
               ('unloading_duration_minutes', 'unloading_duration')
    LOOP
        IF EXISTS (SELECT 1 FROM pg_attribute WHERE attrelid = 'trailer_type'::regclass
                   AND attname = old_column AND attnum > 0 AND NOT attisdropped) THEN
            IF EXISTS (SELECT 1 FROM pg_attribute WHERE attrelid = 'trailer_type'::regclass
                       AND attname = new_column AND attnum > 0 AND NOT attisdropped) THEN
                RAISE EXCEPTION 'Les colonnes % et % existent toutes deux dans trailer_type', old_column, new_column;
            END IF;
            EXECUTE format('ALTER TABLE trailer_type RENAME COLUMN %I TO %I', old_column, new_column);
        END IF;
    END LOOP;
END $$;

ALTER TABLE trailer_type ADD COLUMN IF NOT EXISTS loading_duration integer NOT NULL DEFAULT 30;
ALTER TABLE trailer_type ADD COLUMN IF NOT EXISTS unloading_duration integer NOT NULL DEFAULT 30;
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'trailer_type'::regclass AND conname = 'trailer_type_loading_duration_nonnegative') THEN
        ALTER TABLE trailer_type ADD CONSTRAINT trailer_type_loading_duration_nonnegative CHECK (loading_duration >= 0);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'trailer_type'::regclass AND conname = 'trailer_type_unloading_duration_nonnegative') THEN
        ALTER TABLE trailer_type ADD CONSTRAINT trailer_type_unloading_duration_nonnegative CHECK (unloading_duration >= 0);
    END IF;
END $$;
DO $$
DECLARE
    old_column text;
    new_column text;
BEGIN
    FOR old_column, new_column IN
        VALUES ('loading_duration_minutes', 'loading_duration'),
               ('unloading_duration_minutes', 'unloading_duration')
    LOOP
        IF EXISTS (SELECT 1 FROM pg_attribute WHERE attrelid = 'route'::regclass
                   AND attname = old_column AND attnum > 0 AND NOT attisdropped) THEN
            IF EXISTS (SELECT 1 FROM pg_attribute WHERE attrelid = 'route'::regclass
                       AND attname = new_column AND attnum > 0 AND NOT attisdropped) THEN
                RAISE EXCEPTION 'Les colonnes % et % existent toutes deux dans route', old_column, new_column;
            END IF;
            EXECUTE format('ALTER TABLE route RENAME COLUMN %I TO %I', old_column, new_column);
        END IF;
    END LOOP;
END $$;
ALTER TABLE route ADD COLUMN IF NOT EXISTS loading_duration integer;
ALTER TABLE route ADD COLUMN IF NOT EXISTS unloading_duration integer;

COMMIT;
