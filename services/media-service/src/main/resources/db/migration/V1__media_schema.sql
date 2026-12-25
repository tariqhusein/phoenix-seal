CREATE TABLE IF NOT EXISTS conversation_member_ref (
    conversation_id uuid NOT NULL,
    user_id uuid NOT NULL,
    PRIMARY KEY (conversation_id, user_id)
);

CREATE TABLE IF NOT EXISTS media_attachments (
  media_id        UUID PRIMARY KEY,
  conversation_id UUID NOT NULL,
  uploader_id     UUID NOT NULL,
  size_bytes      BIGINT NOT NULL CHECK (size_bytes >= 0),
  ciphertext_ref  VARCHAR(255) NOT NULL,
  status          VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
  confirmed_at    TIMESTAMP WITH TIME ZONE
);

CREATE INDEX IF NOT EXISTS idx_media_attachments_status_created
  ON media_attachments(status, created_at);

CREATE TABLE IF NOT EXISTS presigned_urls (
  presigned_url_id UUID PRIMARY KEY,
  media_id         UUID NOT NULL REFERENCES media_attachments(media_id),
  blob_key         VARCHAR(255) NOT NULL,
  operation        VARCHAR(20) NOT NULL,
  url              TEXT NOT NULL,
  expires_at       TIMESTAMP WITH TIME ZONE NOT NULL,
  scope            VARCHAR(50) NOT NULL DEFAULT 'single-use',
  created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_presigned_urls_media
  ON presigned_urls(media_id);
