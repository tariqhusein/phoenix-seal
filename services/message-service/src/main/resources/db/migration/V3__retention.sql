-- Retention snapshot on each message row: policy in force when the message was stored.
-- Existing rows take DEFAULT (never auto-deleted) because their original policy is unknown.
-- retention_policy_from is the policy event's occurredAt: it identifies the policy generation
-- a row belongs to, so MESSAGE_COUNT trimming ranks each generation separately even when two
-- generations use the same limit after an intervening policy change.
ALTER TABLE messages
    ADD COLUMN retention_type text NOT NULL DEFAULT 'DEFAULT',
    ADD COLUMN retention_ttl_days integer,
    ADD COLUMN retention_max_messages integer,
    ADD COLUMN retention_policy_from timestamptz;

-- Local projection of each conversation's current retention policy, learned from
-- conversation-service events. Deliberately no FK to conversation_ref: policy events can
-- arrive before (or without) any local conversation row, and backfilling conversation_ref
-- from events is out of scope for retention.
CREATE TABLE conversation_retention_policy (
    conversation_id uuid PRIMARY KEY,
    retention_type text NOT NULL DEFAULT 'DEFAULT',
    retention_ttl_days integer,
    retention_max_messages integer,
    policy_from timestamptz,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX idx_messages_retention_time
    ON messages (conversation_id, retention_type, created_at);
CREATE INDEX idx_messages_retention_count
    ON messages (conversation_id, retention_type, seq);
