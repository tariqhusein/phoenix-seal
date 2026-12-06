CREATE TABLE conversation_ref (
    conversation_id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE conversation_member_ref (
    conversation_id uuid NOT NULL,
    user_id uuid NOT NULL,
    PRIMARY KEY (conversation_id, user_id),
    FOREIGN KEY (conversation_id) REFERENCES conversation_ref(conversation_id)
);

CREATE TABLE conversation_sequences (
    conversation_id uuid PRIMARY KEY,
    last_seq bigint NOT NULL DEFAULT 0,
    FOREIGN KEY (conversation_id) REFERENCES conversation_ref(conversation_id)
);

CREATE TABLE messages (
    message_id uuid PRIMARY KEY,
    conversation_id uuid NOT NULL REFERENCES conversation_ref(conversation_id),
    seq bigint NOT NULL,
    sender_user_id uuid NOT NULL,
    sender_device_id uuid NOT NULL,
    client_message_id text NOT NULL,
    content_type text NOT NULL CHECK (content_type = 'CIPHERTEXT'),
    envelopes jsonb NOT NULL CHECK (jsonb_array_length(envelopes) BETWEEN 1 AND 100),
    request_hash varchar(64) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (conversation_id, seq),
    UNIQUE (sender_device_id, client_message_id)
);

CREATE TABLE outbox (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id uuid NOT NULL UNIQUE,
    event_type text NOT NULL,
    version int NOT NULL,
    aggregate_id uuid NOT NULL,
    partition_key text NOT NULL,
    payload jsonb NOT NULL,
    headers jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    published_at timestamptz,
    attempts int NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT now(),
    last_error text
);

CREATE INDEX idx_outbox_unpublished ON outbox(id) WHERE published_at IS NULL;
