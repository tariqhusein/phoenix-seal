-- Conversations
CREATE TABLE conversation (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  type VARCHAR(20) NOT NULL, -- ONE_TO_ONE, GROUP
  name VARCHAR(200),
  description TEXT,
  participant_limit INT NOT NULL DEFAULT 20,
  retention_policy JSONB NOT NULL DEFAULT '{"type": "DEFAULT"}',
  record_status VARCHAR(20) NOT NULL DEFAULT 'NONE', -- NONE, REQUESTED, APPROVED, REVOKED
  created_by UUID NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Membership
CREATE TABLE membership (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  conversation_id UUID NOT NULL REFERENCES conversation(id) ON DELETE CASCADE,
  user_id UUID NOT NULL,
  role VARCHAR(20) NOT NULL DEFAULT 'MEMBER', -- MEMBER, ADMIN
  joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  UNIQUE (conversation_id, user_id)
);

-- Record Requests
CREATE TABLE record_request (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  conversation_id UUID NOT NULL REFERENCES conversation(id) ON DELETE CASCADE,
  requester_id UUID NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'REQUESTED', -- REQUESTED, APPROVED, DECLINED, REVOKED
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  resolved_at TIMESTAMPTZ,
);

CREATE UNIQUE INDEX uq_record_request_active
  ON record_request (conversation_id, requester_id)
  WHERE status IN ('REQUESTED', 'APPROVED');

-- Config (for participant limit)
CREATE TABLE conversation_config (
  key VARCHAR(50) PRIMARY KEY,
  value VARCHAR(500) NOT NULL
);
INSERT INTO conversation_config (key, value) VALUES ('default_participant_limit', '20');

-- Indexes for common queries
CREATE INDEX idx_membership_user_id ON membership(user_id);
CREATE INDEX idx_membership_conversation_id ON membership(conversation_id);
CREATE INDEX idx_conversation_updated_at ON conversation(updated_at DESC);
CREATE INDEX idx_record_request_conversation_id ON record_request(conversation_id);
