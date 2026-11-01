-- Manual migration. Create and verify a full database backup before applying.
BEGIN;

ALTER TYPE public.role
    ADD VALUE IF NOT EXISTS 'GROUP_LEADER' BEFORE 'MUSICIAN';

ALTER TABLE public.person
    ALTER COLUMN phone DROP NOT NULL;

ALTER TABLE public.token
    ADD COLUMN IF NOT EXISTS group_id BIGINT;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'token_group_id_fk'
          AND conrelid = 'public.token'::regclass
    ) THEN
        ALTER TABLE public.token
            ADD CONSTRAINT token_group_id_fk
            FOREIGN KEY (group_id) REFERENCES public."group" (id) NOT VALID;
    END IF;
END
$$;

ALTER TABLE public.token
    VALIDATE CONSTRAINT token_group_id_fk;

COMMIT;
