CREATE TABLE webhook_endpoints (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    name VARCHAR(120) NOT NULL,
    url VARCHAR(2048) NOT NULL,
    status VARCHAR(32) NOT NULL,
    signing_secret_encrypted VARCHAR(512),
    rate_limit_per_second INTEGER NOT NULL DEFAULT 10,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    deleted_at TIMESTAMPTZ
);

CREATE INDEX idx_webhook_endpoints_user_status
    ON webhook_endpoints (user_id, status);

CREATE TABLE endpoint_subscriptions (
    id UUID PRIMARY KEY,
    endpoint_id UUID NOT NULL REFERENCES webhook_endpoints(id),
    event_type VARCHAR(120) NOT NULL,
    CONSTRAINT uk_endpoint_subscriptions_endpoint_event UNIQUE (endpoint_id, event_type)
);

CREATE INDEX idx_endpoint_subscriptions_event_type
    ON endpoint_subscriptions (event_type);
