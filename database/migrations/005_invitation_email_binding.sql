-- Manual migration. Create and verify a full database backup before applying.
-- Existing tokens retain NULL because their original recipient email is unknown;
-- signup rejects those legacy invitations and requires the inviter to resend them.
BEGIN;

ALTER TABLE public.token
    ADD COLUMN IF NOT EXISTS invitee_email TEXT;

COMMIT;
