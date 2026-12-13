-- Receipts table: one row per (device, conversation, messageSeq)
-- Idempotency key: (device_id, conversation_id, message_seq, client_message_id)
-- Status hierarchy: PENDING < DELIVERED < READ

CREATE TYPE receipt_status AS ENUM ('PENDING', 'DELIVERED', 'READ');

CREATE TABLE receipts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id uuid NOT NULL,
    conversation_id uuid NOT NULL REFERENCES conversation_ref(conversation_id),
    message_seq bigint NOT NULL,
    status receipt_status NOT NULL DEFAULT 'PENDING',
    client_message_id text NOT NULL,
    received_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (device_id, conversation_id, message_seq, client_message_id),
    UNIQUE (device_id, conversation_id, message_seq)
);

CREATE INDEX idx_receipts_conversation_seq ON receipts(conversation_id, message_seq);
CREATE INDEX idx_receipts_device ON receipts(device_id);

-- User message status table: derived status per user per message
-- Status is the max of device receipts (READ > DELIVERED > PENDING)
CREATE TABLE user_message_status (
    user_id uuid NOT NULL,
    conversation_id uuid NOT NULL REFERENCES conversation_ref(conversation_id),
    message_seq bigint NOT NULL,
    status receipt_status NOT NULL DEFAULT 'PENDING',
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, conversation_id, message_seq)
);

CREATE INDEX idx_user_message_status_conversation_seq ON user_message_status(conversation_id, message_seq);

-- Function for fanout checkpoint tracking
CREATE TABLE fanout_checkpoints (
    conversation_id uuid NOT NULL,
    message_seq bigint NOT NULL,
    last_processed_device_id uuid,
    completed boolean NOT NULL DEFAULT false,
    started_at timestamptz NOT NULL DEFAULT now(),
    completed_at timestamptz,
    PRIMARY KEY (conversation_id, message_seq)
);

CREATE INDEX idx_fanout_checkpoints_incomplete ON fanout_checkpoints(conversation_id, message_seq) WHERE completed = false;
