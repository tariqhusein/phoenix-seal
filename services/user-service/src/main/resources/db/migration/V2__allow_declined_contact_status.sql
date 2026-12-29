-- V2__allow_declined_contact_status.sql
-- Declining a pending contact request records DECLINED; V1 only allowed
-- PENDING, ACCEPTED, and BLOCKED.
ALTER TABLE contacts DROP CONSTRAINT IF EXISTS contacts_status_check;
ALTER TABLE contacts ADD CONSTRAINT contacts_status_check
    CHECK (status IN ('PENDING', 'ACCEPTED', 'BLOCKED', 'DECLINED'));
