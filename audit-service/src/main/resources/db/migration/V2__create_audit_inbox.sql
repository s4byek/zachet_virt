CREATE TABLE processed_messages (
    event_id VARCHAR(36) PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL
);

INSERT INTO processed_messages (event_id, processed_at)
SELECT event_id, received_at FROM audit_entries;
