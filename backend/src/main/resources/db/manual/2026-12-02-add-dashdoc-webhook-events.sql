CREATE TABLE IF NOT EXISTS dashdoc_webhook_event (
    id bigint PRIMARY KEY,
    transport_uid varchar(255) NOT NULL,
    event_created timestamp with time zone NOT NULL,
    payload text NOT NULL,
    status varchar(255) NOT NULL,
    attempts integer NOT NULL,
    next_attempt timestamp with time zone NOT NULL,
    last_error text
);

CREATE INDEX IF NOT EXISTS idx_dashdoc_webhook_pending
    ON dashdoc_webhook_event (status, next_attempt, event_created, id);
CREATE INDEX IF NOT EXISTS idx_dashdoc_webhook_transport
    ON dashdoc_webhook_event (transport_uid, status, event_created, id);
