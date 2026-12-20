CREATE TABLE reservation_idempotency (
    principal_id BIGINT NOT NULL,
    operation VARCHAR(80) NOT NULL,
    operation_key UUID NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    state VARCHAR(16) NOT NULL CHECK (state IN ('IN_PROGRESS', 'COMPLETED')),
    reservation_id BIGINT,
    response_body JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    expires_at TIMESTAMPTZ NOT NULL DEFAULT (clock_timestamp() + INTERVAL '24 hours'),
    PRIMARY KEY (principal_id, operation, operation_key),
    CHECK ((state = 'IN_PROGRESS' AND reservation_id IS NULL AND response_body IS NULL)
        OR (state = 'COMPLETED' AND reservation_id IS NOT NULL AND response_body IS NOT NULL))
);

-- Снимок ответа не зависит от дальнейшей оплаты, изменения или отмены брони.
-- Истёкшие ключи сохраняются, чтобы повтор не создал новую бронь.
CREATE INDEX idx_reservation_idempotency_expiry ON reservation_idempotency(expires_at);
