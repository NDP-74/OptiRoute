BEGIN;

LOCK TABLE service, route IN ACCESS EXCLUSIVE MODE;
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_attribute WHERE attrelid = 'service'::regclass
                   AND attname = 'loading_duration_minutes' AND attnum > 0 AND NOT attisdropped)
       OR NOT EXISTS (SELECT 1 FROM pg_attribute WHERE attrelid = 'service'::regclass
                      AND attname = 'unloading_duration_minutes' AND attnum > 0 AND NOT attisdropped) THEN
        RAISE EXCEPTION 'Colonnes de durée du service absentes : migration déjà appliquée ou schéma inattendu';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM empty_trip_refresh WHERE id = 1) THEN
        RAISE EXCEPTION 'État des liaisons à vide absent';
    END IF;
END $$;

UPDATE route SET loading_duration = 30, unloading_duration = 30;
ALTER TABLE service DROP COLUMN loading_duration_minutes;
ALTER TABLE service DROP COLUMN unloading_duration_minutes;
UPDATE empty_trip_refresh SET requested = true, next_attempt = current_timestamp WHERE id = 1;

COMMIT;
