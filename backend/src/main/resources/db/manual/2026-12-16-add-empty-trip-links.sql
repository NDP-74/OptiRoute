CREATE TABLE IF NOT EXISTS empty_trip_refresh (
    id integer PRIMARY KEY CHECK (id = 1),
    requested boolean NOT NULL DEFAULT false,
    next_attempt timestamptz NOT NULL DEFAULT current_timestamp,
    last_error text
);
INSERT INTO empty_trip_refresh (id) VALUES (1) ON CONFLICT DO NOTHING;

CREATE TABLE IF NOT EXISTS empty_trip_link (
    id bigserial PRIMARY KEY,
    -- Keep source identifiers after deletion so enriched obsolete trips can be reported.
    previous_route_id bigint NOT NULL,
    next_route_id bigint NOT NULL,
    connection_key text NOT NULL UNIQUE,
    generated_service_id bigint UNIQUE REFERENCES service(id) ON DELETE SET NULL,
    input_signature text NOT NULL,
    status varchar(255) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'DONE', 'FAILED', 'CONFLICT')),
    attempts integer NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_attempt timestamptz NOT NULL DEFAULT current_timestamp,
    warning text,
    last_error text,
    UNIQUE (previous_route_id, next_route_id)
);
CREATE INDEX IF NOT EXISTS idx_empty_trip_pending ON empty_trip_link (next_attempt, id) WHERE status = 'PENDING';
