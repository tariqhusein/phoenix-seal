-- V1__create_presence_tables.sql
-- Creates the device_heartbeat, user_presence_state, and presence_outbox tables

CREATE TABLE IF NOT EXISTS device_heartbeat (
    device_id UUID NOT NULL PRIMARY KEY,
    user_id UUID NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    ttl_seconds INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_device_heartbeat_user_id ON device_heartbeat(user_id);
CREATE INDEX IF NOT EXISTS idx_device_heartbeat_received_at ON device_heartbeat(received_at);

CREATE TABLE IF NOT EXISTS user_presence_state (
    user_id UUID NOT NULL PRIMARY KEY,
    presence VARCHAR(10) NOT NULL CHECK (presence IN ('ONLINE', 'OFFLINE')),
    last_emitted_at TIMESTAMPTZ NOT NULL,
    last_derived_at TIMESTAMPTZ NOT NULL,
    consecutive_same_state_count INTEGER NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS presence_outbox (
    id BIGSERIAL PRIMARY KEY,
    event_type VARCHAR(100) NOT NULL,
    payload JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    published_at TIMESTAMPTZ,
    retry_count INTEGER NOT NULL DEFAULT 0,
    last_error TEXT
);

CREATE INDEX IF NOT EXISTS idx_presence_outbox_unpublished ON presence_outbox(published_at) WHERE published_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_presence_outbox_created_at ON presence_outbox(created_at);
