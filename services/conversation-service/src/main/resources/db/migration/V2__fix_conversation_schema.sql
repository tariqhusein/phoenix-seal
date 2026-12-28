-- V2 migration: add Hibernate version column and convert retention_policy to TEXT
ALTER TABLE conversation ADD COLUMN IF NOT EXISTS version BIGINT;
ALTER TABLE conversation ALTER COLUMN retention_policy TYPE TEXT USING retention_policy::text;