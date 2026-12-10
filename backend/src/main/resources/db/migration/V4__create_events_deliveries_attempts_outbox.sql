CREATE TABLE events (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    event_type VARCHAR(120) NOT NULL,
    source VARCHAR(120) NOT NULL,
    payload JSONB NOT NULL,
    idempotency_key VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL
);

CREATE UNIQUE INDEX uk_events_user_idempotency
    ON events (user_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX idx_events_user_created
    ON events (user_id, created_at DESC);

CREATE TABLE deliveries (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL REFERENCES events(id),
    endpoint_id UUID NOT NULL REFERENCES webhook_endpoints(id),
    endpoint_url_snapshot VARCHAR(2048) NOT NULL,
    status VARCHAR(32) NOT NULL,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL,
    locked_by VARCHAR(120),
    locked_until TIMESTAMPTZ,
    claim_token UUID,
    last_http_status INTEGER,
    last_error VARCHAR(1000),
    response_time_ms BIGINT,
    manual_retry_by UUID REFERENCES users(id),
    manual_retry_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_deliveries_status_next_attempt
    ON deliveries (status, next_attempt_at);

CREATE INDEX idx_deliveries_endpoint_status
    ON deliveries (endpoint_id, status);

CREATE INDEX idx_deliveries_event_id
    ON deliveries (event_id);

CREATE TABLE delivery_attempts (
    id UUID PRIMARY KEY,
    delivery_id UUID NOT NULL REFERENCES deliveries(id),
    attempt_number INTEGER NOT NULL,
    http_status INTEGER,
    response_time_ms BIGINT,
    error_type VARCHAR(120),
    error_message VARCHAR(1000),
    started_at TIMESTAMPTZ NOT NULL,
    finished_at TIMESTAMPTZ NOT NULL,
    trigger_type VARCHAR(32) NOT NULL,
    CONSTRAINT uk_delivery_attempts_delivery_attempt UNIQUE (delivery_id, attempt_number)
);

CREATE INDEX idx_delivery_attempts_delivery_attempt
    ON delivery_attempts (delivery_id, attempt_number);

CREATE TABLE outbox (
    id UUID PRIMARY KEY,
    delivery_id UUID NOT NULL REFERENCES deliveries(id),
    job_type VARCHAR(64) NOT NULL,
    available_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,
    publish_attempts INTEGER NOT NULL DEFAULT 0,
    last_error VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_outbox_unpublished_available
    ON outbox (available_at)
    WHERE published_at IS NULL;
