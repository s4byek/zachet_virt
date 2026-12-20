CREATE TABLE outbox_events (
    event_id UUID PRIMARY KEY,
    reservation_id BIGINT NOT NULL,
    routing_key VARCHAR(100) NOT NULL,
    payload TEXT NOT NULL,
    request_id VARCHAR(36) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,
    attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

CREATE INDEX idx_outbox_pending
    ON outbox_events(next_attempt_at, occurred_at, event_id)
    WHERE published_at IS NULL;
